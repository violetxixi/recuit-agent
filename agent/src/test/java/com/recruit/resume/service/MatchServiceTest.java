package com.recruit.resume.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.interview.service.InterviewInvitationService;
import com.recruit.resume.dto.MatchResultVO;
import com.recruit.resume.dto.MatchRunRequest;
import com.recruit.resume.dto.MatchWeightRequest;
import com.recruit.resume.entity.JobDescription;
import com.recruit.resume.entity.MatchResult;
import com.recruit.resume.entity.MatchWeight;
import com.recruit.resume.entity.Resume;
import com.recruit.resume.mapper.JobDescriptionMapper;
import com.recruit.resume.mapper.MatchResultMapper;
import com.recruit.resume.mapper.MatchWeightMapper;
import com.recruit.resume.mapper.ResumeMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * MatchService 单元测试（Mapper 全 mock，不发真实 SQL）。
 * 覆盖：默认权重、五维评分执行、越权 403、权重校验。
 */
@ExtendWith(MockitoExtension.class)
class MatchServiceTest {

    private static final Long ME = 100L;
    private static final Long OTHER = 999L;

    @Mock private JobDescriptionMapper jobMapper;
    @Mock private ResumeMapper resumeMapper;
    @Mock private MatchResultMapper resultMapper;
    @Mock private MatchWeightMapper weightMapper;
    @Mock private InterviewInvitationService interviewInvitationService;

    @InjectMocks private MatchService service;

    private MockedStatic<CurrentUserHolder> holderMock;

    @BeforeEach
    void setUp() {
        holderMock = mockStatic(CurrentUserHolder.class);
        holderMock.when(CurrentUserHolder::getUserId).thenReturn(ME);
    }

    @AfterEach
    void tearDown() {
        holderMock.close();
    }

    @Test
    void run_scoresResumeAndPersists() {
        JobDescription jd = job(1L, ME);
        Resume resume = resume(10L, ME);

        when(jobMapper.selectById(1L)).thenReturn(jd);
        when(resumeMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of(resume));
        when(weightMapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        when(resultMapper.selectOne(any(QueryWrapper.class))).thenReturn(null);

        MatchRunRequest request = new MatchRunRequest();
        request.setJdId(1L);

        List<MatchResultVO> results = service.run(request);

        assertThat(results).hasSize(1);
        MatchResultVO vo = results.get(0);
        assertThat(vo.getResumeName()).isEqualTo("张三");
        assertThat(vo.getJdTitle()).isEqualTo("Java开发工程师");
        assertThat(vo.getEducationScore()).isEqualByComparingTo(new BigDecimal("100.0"));
        assertThat(vo.getTotalScore().doubleValue()).isBetween(0.0, 100.0);
        assertThat(vo.getMatchedPoints()).isNotEmpty();
        verify(resultMapper).insert(any(MatchResult.class));
    }

    @Test
    void run_otherUsersJd_throws403() {
        when(jobMapper.selectById(1L)).thenReturn(job(1L, OTHER));

        MatchRunRequest request = new MatchRunRequest();
        request.setJdId(1L);

        assertThatThrownBy(() -> service.run(request))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
    }

    @Test
    void updateWeights_allZero_throws() {
        when(weightMapper.selectOne(any(QueryWrapper.class))).thenReturn(null);

        MatchWeightRequest request = new MatchWeightRequest();
        request.setEducationWeight(0);
        request.setExperienceWeight(0);
        request.setSkillWeight(0);
        request.setDutyWeight(0);
        request.setRequirementWeight(0);

        assertThatThrownBy(() -> service.updateWeights(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("权重");
    }

    @Test
    void updateWeights_insertsWhenAbsent() {
        when(weightMapper.selectOne(any(QueryWrapper.class))).thenReturn(null);

        MatchWeightRequest request = new MatchWeightRequest();
        request.setEducationWeight(10);
        request.setExperienceWeight(10);
        request.setSkillWeight(40);
        request.setDutyWeight(20);
        request.setRequirementWeight(20);

        MatchWeightRequest saved = service.updateWeights(request);

        assertThat(saved.getSkillWeight()).isEqualTo(40);
        verify(weightMapper).insert(any(MatchWeight.class));
    }

    private JobDescription job(Long id, Long userId) {
        JobDescription jd = new JobDescription();
        jd.setId(id);
        jd.setUserId(userId);
        jd.setTitle("Java开发工程师");
        jd.setResponsibilities("负责后端服务开发，参与微服务架构设计");
        jd.setRequirements("本科及以上学历，3年以上Java开发经验，熟悉Spring、MySQL、Redis");
        jd.setKeywords("Java,Spring,MySQL,Redis");
        return jd;
    }

    private Resume resume(Long id, Long userId) {
        Resume resume = new Resume();
        resume.setId(id);
        resume.setUserId(userId);
        resume.setName("张三");
        resume.setEducation("本科");
        resume.setWorkYears(new BigDecimal("4"));
        resume.setSkills("Java,Spring,MyBatis,MySQL");
        resume.setWorkExperience("负责后端服务开发，参与微服务架构设计，使用Spring Boot和MySQL");
        resume.setRawText("张三 本科 计算机科学与技术 4年经验 Java Spring MySQL Redis 微服务 后端服务开发");
        return resume;
    }
}
