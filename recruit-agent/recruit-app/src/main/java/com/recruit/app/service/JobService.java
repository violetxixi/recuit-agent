package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.common.util.JsonUtil;
import com.recruit.domain.dto.MatchDtos;
import com.recruit.domain.entity.JdSetting;
import com.recruit.domain.entity.Job;
import com.recruit.domain.entity.MatchRecord;
import com.recruit.infra.mapper.JdSettingMapper;
import com.recruit.infra.mapper.JobMapper;
import com.recruit.infra.mapper.MatchMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 岗位与招聘门槛维护。
 */
@Service
@RequiredArgsConstructor
public class JobService {

    private final JobMapper jobMapper;
    private final JdSettingMapper jdSettingMapper;
    private final MatchMapper matchMapper;
    private final DataScopeService dataScopeService;

    public List<MatchDtos.JobVO> list(String status) {
        LambdaQueryWrapper<Job> wrapper = new LambdaQueryWrapper<Job>()
                .eq(Job::getDelFlag, "0")
                .eq(StringUtils.hasText(status), Job::getStatus, status)
                .orderByDesc(Job::getId);
        dataScopeService.applyDirect(wrapper, Job::getDeptId, Job::getOwnerUserId);
        List<Job> jobs = jobMapper.selectList(wrapper);
        return jobs.stream().map(this::toVo).toList();
    }

    public MatchDtos.JobVO detail(Long id) {
        return toVo(requireJob(id));
    }

    @Transactional
    public MatchDtos.JobVO save(MatchDtos.JobSaveRequest request) {
        Job job = new Job();
        job.setJobCode(StringUtils.hasText(request.jobCode()) ? request.jobCode() : "JOB-" + System.currentTimeMillis());
        job.setTitle(request.title());
        job.setDeptId(request.deptId());
        job.setCity(request.city());
        job.setJobType(StringUtils.hasText(request.jobType()) ? request.jobType() : "FULL_TIME");
        job.setJdText(request.jdText());
        job.setRequirementsJson(StringUtils.hasText(request.requirementsJson()) ? request.requirementsJson() : "{}");
        job.setStatus("OPEN");
        job.setVersion(1);
        job.setPublishTime(LocalDateTime.now());
        job.setHeadcount(1);
        jobMapper.insert(job);

        JdSetting setting = new JdSetting();
        setting.setJobId(job.getId());
        setting.setRecommendScore(80);
        setting.setHoldScore(60);
        setting.setDegreeRequired("本科");
        setting.setMinYears(BigDecimal.valueOf(3));
        setting.setCityRequired(request.city());
        setting.setSkillsRequired("[]");
        setting.setHardFilterEnabled("1");
        setting.setEnabled("1");
        setting.setVersion(1);
        jdSettingMapper.insert(setting);
        return toVo(job);
    }

    @Transactional
    public MatchDtos.JobVO updateSetting(Long jobId, Integer recommendScore, Integer holdScore,
                                         String degreeRequired, BigDecimal minYears, List<String> skills) {
        Job job = requireJob(jobId);
        JdSetting setting = jdSettingMapper.selectOne(new LambdaQueryWrapper<JdSetting>()
                .eq(JdSetting::getJobId, jobId).eq(JdSetting::getDelFlag, "0").last("LIMIT 1"));
        if (setting == null) {
            setting = new JdSetting();
            setting.setJobId(jobId);
            setting.setVersion(1);
            setting.setEnabled("1");
            setting.setHardFilterEnabled("1");
        }
        if (recommendScore != null) {
            setting.setRecommendScore(recommendScore);
        }
        if (holdScore != null) {
            setting.setHoldScore(holdScore);
        }
        if (StringUtils.hasText(degreeRequired)) {
            setting.setDegreeRequired(degreeRequired);
        }
        if (minYears != null) {
            setting.setMinYears(minYears);
        }
        if (skills != null) {
            setting.setSkillsRequired(JsonUtil.safeJson(skills));
        }
        setting.setVersion(setting.getVersion() == null ? 1 : setting.getVersion() + 1);
        if (setting.getId() == null) {
            jdSettingMapper.insert(setting);
        } else {
            jdSettingMapper.updateById(setting);
        }
        return toVo(job);
    }

    public Job requireJob(Long id) {
        Job job = jobMapper.selectById(id);
        if (job == null || !"0".equals(job.getDelFlag())) {
            throw new BizException(ErrorCode.RECRUIT_JOB_NOT_FOUND);
        }
        dataScopeService.assertJob(job.getId());
        return job;
    }

    private MatchDtos.JobVO toVo(Job job) {
        JdSetting setting = jdSettingMapper.selectOne(new LambdaQueryWrapper<JdSetting>()
                .eq(JdSetting::getJobId, job.getId()).eq(JdSetting::getDelFlag, "0").last("LIMIT 1"));
        Long matchCount = matchMapper.selectCount(new LambdaQueryWrapper<MatchRecord>()
                .eq(MatchRecord::getJobId, job.getId()).eq(MatchRecord::getDelFlag, "0"));
        List<String> skills = List.of();
        if (setting != null && StringUtils.hasText(setting.getSkillsRequired())) {
            try {
                skills = JsonUtil.mapper().readValue(setting.getSkillsRequired(),
                        new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {
                        });
            } catch (Exception ignored) {
                skills = List.of();
            }
        }
        return new MatchDtos.JobVO(job.getId(), job.getJobCode(), job.getTitle(), job.getCity(),
                job.getJobType(), job.getStatus(), job.getVersion(), job.getOwnerUserId(),
                setting == null ? null : setting.getRecommendScore(),
                setting == null ? null : setting.getHoldScore(),
                setting == null ? null : setting.getDegreeRequired(),
                setting == null ? null : setting.getMinYears(),
                setting == null ? null : setting.getCityRequired(),
                skills, matchCount == null ? 0 : matchCount);
    }
}
