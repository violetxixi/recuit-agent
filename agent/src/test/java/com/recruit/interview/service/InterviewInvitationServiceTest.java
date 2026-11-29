package com.recruit.interview.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.interview.ai.service.AiInterviewService;
import com.recruit.interview.config.InterviewProperties;
import com.recruit.interview.dto.InterviewInvitationVO;
import com.recruit.interview.dto.InterviewPublicResult;
import com.recruit.interview.dto.InterviewSettingVO;
import com.recruit.interview.dto.InterviewSlot;
import com.recruit.interview.entity.InterviewInvitation;
import com.recruit.interview.entity.InterviewReminderTask;
import com.recruit.interview.mapper.InterviewInvitationMapper;
import com.recruit.interview.mapper.InterviewReminderTaskMapper;
import com.recruit.interview.meeting.MeetingProvider;
import com.recruit.llm.service.LlmModelService;
import com.recruit.mailbox.entity.UserMailbox;
import com.recruit.mailbox.mapper.UserMailboxMapper;
import com.recruit.resume.entity.JobDescription;
import com.recruit.resume.entity.MatchResult;
import com.recruit.resume.entity.Resume;
import com.recruit.resume.mapper.JobDescriptionMapper;
import com.recruit.resume.mapper.MatchResultMapper;
import com.recruit.resume.mapper.ResumeMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * InterviewInvitationService 单元测试（Mapper / 邮件 / 会议全部 mock）。
 * 覆盖：分数线判定、重复邀约跳过、邀约创建与发信、候选人确认生成定时任务、拒绝、越权 403。
 */
@ExtendWith(MockitoExtension.class)
class InterviewInvitationServiceTest {

    private static final Long ME = 100L;
    private static final Long OTHER = 999L;

    @Mock private InterviewInvitationMapper invitationMapper;
    @Mock private InterviewReminderTaskMapper taskMapper;
    @Mock private InterviewSettingService settingService;
    @Mock private InterviewLogService logService;
    @Mock private InterviewMailService mailService;
    @Mock private MeetingProvider meetingProvider;
    @Mock private LlmModelService llmModelService;
    @Mock private ResumeMapper resumeMapper;
    @Mock private JobDescriptionMapper jobMapper;
    @Mock private MatchResultMapper matchMapper;
    @Mock private UserMailboxMapper mailboxMapper;
    @Mock private AiInterviewService aiInterviewService;

    /** 与 Spring Boot 默认 ObjectMapper 保持一致：LocalDateTime 以 ISO 字符串序列化 */
    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private InterviewProperties properties;
    private InterviewInvitationService service;

    @BeforeEach
    void setUp() {
        properties = new InterviewProperties();
        service = new InterviewInvitationService(invitationMapper, taskMapper, settingService, logService,
                mailService, meetingProvider, llmModelService, resumeMapper, jobMapper, matchMapper,
                mailboxMapper, properties, objectMapper, aiInterviewService);
    }

    @Test
    void tryAutoInvite_belowThreshold_skips() {
        when(settingService.getSettingForUser(ME)).thenReturn(new InterviewSettingVO(true, 85, 85));

        InterviewInvitationVO result = service.tryAutoInvite(ME, match("70.0"), resume(), job());

        assertThat(result).isNull();
        verify(invitationMapper, never()).insert(any(InterviewInvitation.class));
    }

    @Test
    void tryAutoInvite_duplicateInvitation_skips() {
        when(settingService.getSettingForUser(ME)).thenReturn(new InterviewSettingVO(true, 85, 85));
        when(invitationMapper.selectOne(any(QueryWrapper.class))).thenReturn(new InterviewInvitation());

        InterviewInvitationVO result = service.tryAutoInvite(ME, match("90.0"), resume(), job());

        assertThat(result).isNull();
        verify(invitationMapper, never()).insert(any(InterviewInvitation.class));
    }

    @Test
    void tryAutoInvite_meetsThreshold_createsAndSends() throws Exception {
        stubInviteCreation();

        InterviewInvitationVO vo = service.tryAutoInvite(ME, match("88.0"), resume(), job());

        assertThat(vo).isNotNull();
        assertThat(vo.getStatus()).isEqualTo(InterviewInvitation.STATUS_PENDING_CONFIRM);
        assertThat(vo.getSlots()).hasSize(3);
        assertThat(vo.getMeetingUrl()).isEqualTo("https://meet.jit.si/room-1");
        assertThat(vo.getScore()).isEqualByComparingTo(new BigDecimal("88.0"));
        verify(invitationMapper).insert(any(InterviewInvitation.class));
        verify(mailService).sendInvitation(any(InterviewInvitation.class), anyList(), any());
    }

    @Test
    void confirm_createsReminderTask() throws Exception {
        LocalDateTime slotStart = LocalDateTime.now().plusDays(2).withHour(10).withMinute(0).withSecond(0).withNano(0);
        InterviewSlot first = new InterviewSlot(0, slotStart, slotStart.plusHours(1), "第一场");
        InterviewSlot second = new InterviewSlot(1, slotStart.plusDays(1), slotStart.plusDays(1).plusHours(1), "第二场");
        InterviewInvitation invitation = pendingInvitation(List.of(first, second));

        when(invitationMapper.selectOne(any(QueryWrapper.class))).thenReturn(invitation);
        when(taskMapper.selectOne(any(QueryWrapper.class))).thenReturn(null);

        InterviewPublicResult result = service.confirm("token-1", 1);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getScheduledStart()).isEqualTo(second.getStart());
        assertThat(invitation.getStatus()).isEqualTo(InterviewInvitation.STATUS_CONFIRMED);
        assertThat(invitation.getConfirmedSlot()).isEqualTo(1);
        verify(invitationMapper).updateById(invitation);
        // 确认后立即创建定时任务，执行时间 = 面试开始 - 10 分钟
        verify(taskMapper).insert(argThat((InterviewReminderTask task) ->
                InterviewReminderTask.STATUS_WAITING.equals(task.getStatus())
                        && task.getExecuteAt().equals(second.getStart().minusMinutes(10))));
    }

    @Test
    void reject_marksRejected() throws Exception {
        InterviewInvitation invitation = pendingInvitation(List.of(
                new InterviewSlot(0, LocalDateTime.now().plusDays(1), LocalDateTime.now().plusDays(1).plusHours(1), "第一场")));
        when(invitationMapper.selectOne(any(QueryWrapper.class))).thenReturn(invitation);

        InterviewPublicResult result = service.reject("token-1");

        assertThat(result.isSuccess()).isTrue();
        assertThat(invitation.getStatus()).isEqualTo(InterviewInvitation.STATUS_REJECTED);
        assertThat(invitation.getRejectedAt()).isNotNull();
        verify(invitationMapper).updateById(invitation);
    }

    @Test
    void detail_otherUsersInvitation_throws403() {
        InterviewInvitation invitation = pendingInvitation(List.of());
        invitation.setUserId(OTHER);
        when(invitationMapper.selectById(5L)).thenReturn(invitation);

        try (MockedStatic<CurrentUserHolder> holderMock = mockStatic(CurrentUserHolder.class)) {
            holderMock.when(CurrentUserHolder::getUserId).thenReturn(ME);
            assertThatThrownBy(() -> service.detail(5L))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
        }
    }

    // ==================== 辅助 ====================

    /** 组装「满足自动邀约条件」所需的所有 mock */
    private void stubInviteCreation() throws Exception {
        when(settingService.getSettingForUser(ME)).thenReturn(new InterviewSettingVO(true, 85, 85));
        when(invitationMapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        when(mailService.isConfigured()).thenReturn(true);
        UserMailbox mailbox = new UserMailbox();
        mailbox.setEmail("hr@example.com");
        mailbox.setVerified(1);
        mailbox.setIsDefault(1);
        when(mailboxMapper.selectOne(any(QueryWrapper.class))).thenReturn(mailbox);
        when(meetingProvider.createMeeting(any(), any(), any()))
                .thenReturn(new MeetingProvider.MeetingInfo("https://meet.jit.si/room-1", "room-1"));
        when(llmModelService.resolveActiveModelForUser(ME)).thenReturn(null);
    }

    private InterviewInvitation pendingInvitation(List<InterviewSlot> slots) {
        InterviewInvitation invitation = new InterviewInvitation();
        invitation.setId(5L);
        invitation.setUserId(ME);
        invitation.setToken("token-1");
        invitation.setStatus(InterviewInvitation.STATUS_PENDING_CONFIRM);
        invitation.setCreateTime(LocalDateTime.now());
        invitation.setCandidateEmail("candidate@example.com");
        try {
            invitation.setSlotsJson(objectMapper.writeValueAsString(slots));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return invitation;
    }

    private MatchResult match(String score) {
        MatchResult match = new MatchResult();
        match.setId(1L);
        match.setUserId(ME);
        match.setResumeId(10L);
        match.setJdId(20L);
        match.setTotalScore(new BigDecimal(score));
        return match;
    }

    private Resume resume() {
        Resume resume = new Resume();
        resume.setId(10L);
        resume.setUserId(ME);
        resume.setName("张三");
        resume.setFileName("张三-Java.pdf");
        resume.setEmail("candidate@example.com");
        return resume;
    }

    private JobDescription job() {
        JobDescription jd = new JobDescription();
        jd.setId(20L);
        jd.setUserId(ME);
        jd.setTitle("Java开发工程师");
        return jd;
    }
}
