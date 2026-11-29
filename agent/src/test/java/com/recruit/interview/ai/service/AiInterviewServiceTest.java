package com.recruit.interview.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.interview.ai.dto.AiInterviewPublicVO;
import com.recruit.interview.ai.entity.AiInterview;
import com.recruit.interview.ai.entity.AiInterviewQa;
import com.recruit.interview.ai.mapper.AiInterviewMapper;
import com.recruit.interview.ai.mapper.AiInterviewQaMapper;
import com.recruit.interview.config.AiInterviewProperties;
import com.recruit.interview.config.InterviewProperties;
import com.recruit.interview.entity.InterviewInvitation;
import com.recruit.interview.mapper.InterviewInvitationMapper;
import com.recruit.llm.entity.LlmModelConfig;
import com.recruit.llm.service.ChatModelFactory;
import com.recruit.llm.service.LlmModelService;
import com.recruit.resume.mapper.JobDescriptionMapper;
import com.recruit.resume.mapper.ResumeMapper;
import dev.langchain4j.model.chat.ChatModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AiInterviewService 单元测试（Mapper / 模型全部 mock）。
 * <p>
 * 覆盖：无效 token、状态校验、链接过期、答满轮次自动评分、评分 JSON 解析失败兜底、
 * 越权创建 403、开始面试出题。按项目约定不在此处实际运行，仅作为回归保障。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AiInterviewServiceTest {

    private static final Long ME = 100L;
    private static final Long OTHER = 999L;

    @Mock private AiInterviewMapper interviewMapper;
    @Mock private AiInterviewQaMapper qaMapper;
    @Mock private InterviewInvitationMapper invitationMapper;
    @Mock private ResumeMapper resumeMapper;
    @Mock private JobDescriptionMapper jobMapper;
    @Mock private LlmModelService llmModelService;
    @Mock private ChatModelFactory chatModelFactory;
    @Mock private ChatModel chatModel;

    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private AiInterviewProperties properties;
    private InterviewProperties interviewProperties;
    private AiInterviewService service;

    @BeforeEach
    void setUp() {
        properties = new AiInterviewProperties();
        interviewProperties = new InterviewProperties();
        service = new AiInterviewService(interviewMapper, qaMapper, invitationMapper, resumeMapper, jobMapper,
                llmModelService, chatModelFactory, properties, interviewProperties, objectMapper);
    }

    @Test
    void answer_invalidToken_throws() {
        when(interviewMapper.selectOne(any(QueryWrapper.class))).thenReturn(null);

        assertThatThrownBy(() -> service.answer("bad-token", "我的回答"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("面试链接无效");
    }

    @Test
    void answer_notInProgress_throws() {
        when(interviewMapper.selectOne(any(QueryWrapper.class))).thenReturn(interview(AiInterview.STATUS_CREATED));

        assertThatThrownBy(() -> service.answer("token-1", "我的回答"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("尚未开始");
    }

    @Test
    void answer_expired_marksExpiredAndThrows() {
        AiInterview interview = interview(AiInterview.STATUS_IN_PROGRESS);
        interview.setExpireAt(LocalDateTime.now().minusHours(1));
        when(interviewMapper.selectOne(any(QueryWrapper.class))).thenReturn(interview);
        when(interviewMapper.update(any(), any())).thenReturn(1);

        assertThatThrownBy(() -> service.answer("token-1", "我的回答"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已过期");
        assertThat(interview.getStatus()).isEqualTo(AiInterview.STATUS_EXPIRED);
    }

    @Test
    void answer_lastRound_autoCompletesWithScore() {
        AiInterview interview = interview(AiInterview.STATUS_IN_PROGRESS);
        interview.setTotalRounds(2);
        interview.setAnsweredRounds(1);
        interview.setCurrentRound(2);

        AiInterviewQa first = qa(1, "请介绍一个项目", "我负责了订单系统");
        AiInterviewQa current = qa(2, "项目中最大的挑战是什么？", null);
        when(interviewMapper.selectOne(any(QueryWrapper.class))).thenReturn(interview);
        when(qaMapper.selectOne(any(QueryWrapper.class))).thenReturn(current);
        when(qaMapper.update(any(), any())).thenReturn(1);
        when(qaMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of(first, current));
        when(interviewMapper.update(any(), any())).thenReturn(1);
        stubModel("{\"technical\":20,\"project\":20,\"communication\":20,\"fit\":20,\"total\":80,"
                + "\"strengths\":\"项目经验扎实\",\"risks\":\"表达偏简略\",\"suggestion\":\"补充量化结果\","
                + "\"summary\":\"整体表现良好\"}");

        AiInterviewPublicVO result = service.answer("token-1", "我通过分库分表解决了性能问题");

        assertThat(result.getStatus()).isEqualTo(AiInterview.STATUS_COMPLETED);
        assertThat(result.getReport()).isNotNull();
        assertThat(result.getReport().getScore()).isEqualByComparingTo("80");
        assertThat(result.getReport().getTechnicalScore()).isEqualTo(20);
        assertThat(result.getReport().getStrengths()).isEqualTo("项目经验扎实");
        verify(qaMapper).update(any(), any());
    }

    @Test
    void finish_unparsableScore_fallsBackToZero() {
        AiInterview interview = interview(AiInterview.STATUS_IN_PROGRESS);
        interview.setTotalRounds(6);
        interview.setAnsweredRounds(1);
        interview.setCurrentRound(1);
        when(interviewMapper.selectOne(any(QueryWrapper.class))).thenReturn(interview);
        when(qaMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of(qa(1, "自我介绍", "我是张三")));
        when(interviewMapper.update(any(), any())).thenReturn(1);
        stubModel("抱歉，我无法按指定格式输出。");

        AiInterviewPublicVO result = service.finish("token-1");

        assertThat(result.getStatus()).isEqualTo(AiInterview.STATUS_COMPLETED);
        assertThat(result.getReport().getScore()).isEqualByComparingTo("0");
        assertThat(result.getReport().getSummary()).contains("抱歉");
    }

    @Test
    void start_generatesFirstQuestion() {
        AiInterview interview = interview(AiInterview.STATUS_CREATED);
        interview.setTotalRounds(6);
        when(interviewMapper.selectOne(any(QueryWrapper.class))).thenReturn(interview);
        when(interviewMapper.update(any(), any())).thenReturn(1);
        when(qaMapper.selectList(any(QueryWrapper.class)))
                .thenReturn(List.of(qa(1, "请先做一个简短的自我介绍", null)));
        stubModel("请先做一个简短的自我介绍");

        AiInterviewPublicVO result = service.start("token-1");

        assertThat(result.getStatus()).isEqualTo(AiInterview.STATUS_IN_PROGRESS);
        assertThat(result.getCurrentRound()).isEqualTo(1);
        assertThat(result.getCurrentQuestion()).isEqualTo("请先做一个简短的自我介绍");
        verify(qaMapper).insert(any(AiInterviewQa.class));
    }

    @Test
    void createOrReuse_otherUsersInvitation_throws403() {
        InterviewInvitation invitation = new InterviewInvitation();
        invitation.setId(5L);
        invitation.setUserId(OTHER);
        when(invitationMapper.selectById(5L)).thenReturn(invitation);

        try (MockedStatic<CurrentUserHolder> holderMock = mockStatic(CurrentUserHolder.class)) {
            holderMock.when(CurrentUserHolder::getUserId).thenReturn(ME);
            assertThatThrownBy(() -> service.createOrReuse(5L))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
        }
    }

    // ==================== 辅助 ====================

    private void stubModel(String reply) {
        LlmModelConfig config = new LlmModelConfig();
        config.setId(1L);
        config.setModelId("test-model");
        when(llmModelService.resolveActiveModelForUser(ME)).thenReturn(config);
        when(chatModelFactory.build(any(LlmModelConfig.class))).thenReturn(chatModel);
        when(chatModel.chat(anyString())).thenReturn(reply);
    }

    private AiInterview interview(String status) {
        AiInterview interview = new AiInterview();
        interview.setId(1L);
        interview.setUserId(ME);
        interview.setInvitationId(5L);
        interview.setJdTitle("Java 开发工程师");
        interview.setCandidateName("张三");
        interview.setCandidateEmail("candidate@example.com");
        interview.setToken("token-1");
        interview.setStatus(status);
        interview.setTotalRounds(6);
        interview.setAnsweredRounds(0);
        interview.setCurrentRound(0);
        interview.setResumeText("姓名：张三；技能：Java、MySQL");
        interview.setJdText("岗位职责：负责后端服务开发；任职要求：熟悉 Java");
        interview.setExpireAt(LocalDateTime.now().plusHours(24));
        interview.setCreateTime(LocalDateTime.now());
        interview.setUpdateTime(LocalDateTime.now());
        return interview;
    }

    private AiInterviewQa qa(int roundNo, String question, String answer) {
        AiInterviewQa qa = new AiInterviewQa();
        qa.setId((long) roundNo);
        qa.setInterviewId(1L);
        qa.setRoundNo(roundNo);
        qa.setQuestion(question);
        qa.setAnswer(answer);
        qa.setAskedAt(LocalDateTime.now());
        return qa;
    }
}
