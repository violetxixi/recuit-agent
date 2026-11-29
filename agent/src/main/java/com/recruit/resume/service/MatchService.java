package com.recruit.resume.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.PageResult;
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
import com.recruit.resume.support.ResumeRuleParser;
import com.recruit.resume.support.SkillDictionary;
import com.recruit.resume.support.TextSimilarity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 简历-岗位匹配服务（纯规则评分 + 可配置权重）。
 * <p>
 * 五个维度：
 * <ul>
 *   <li>学历匹配度：简历学历档位 vs 岗位学历要求；</li>
 *   <li>工作经验匹配度：简历工作年限 vs 岗位年限要求；</li>
 *   <li>核心技能匹配度：岗位技能集合被简历覆盖的比例；</li>
 *   <li>岗位职责契合度：职责文本与工作经历文本的词汇重合度（F1）；</li>
 *   <li>任职要求满足度：任职要求文本与简历全文的词汇重合度（F1）。</li>
 * </ul>
 * 总分 = sum(维度分 × 权重) / sum(权重)，权重由每个用户单独配置，默认 15/20/35/15/15。
 * 结果按 (resume_id, jd_id) upsert，重复匹配只更新不重复插入。
 */
@Service
public class MatchService {

    private static final Logger log = LoggerFactory.getLogger(MatchService.class);

    /** 默认权重：学历15 / 经验20 / 技能35 / 职责15 / 要求15 */
    private static final int DEFAULT_EDUCATION = 15;
    private static final int DEFAULT_EXPERIENCE = 20;
    private static final int DEFAULT_SKILL = 35;
    private static final int DEFAULT_DUTY = 15;
    private static final int DEFAULT_REQUIREMENT = 15;

    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 100;

    /** 岗位学历要求：优先匹配 "本科及以上" 这类明确表述 */
    private static final Pattern EDUCATION_STRICT = Pattern.compile(
            "(博士|硕士|研究生|本科|学士|大专|专科|高中|中专)\\s*(?:及|或)?以上");
    private static final Pattern EDUCATION_ANY = Pattern.compile(
            "(博士|硕士|研究生|本科|学士|大专|专科|高中|中专)");

    /** 岗位经验年限：支持 "3年以上Java开发经验"、"3-5年"、"工作年限：3" 等写法 */
    private static final Pattern[] EXPERIENCE_PATTERNS = {
            Pattern.compile("(?<![0-9])(\\d{1,2})\\s*年(?:以上)?[^\\n。；;]{0,10}经验"),
            Pattern.compile("工作经验\\s*[:：]?\\s*(\\d{1,2})\\s*年?"),
            Pattern.compile("(?<![0-9])(\\d{1,2})\\s*[-~至]\\s*\\d{1,2}\\s*年")
    };

    private final JobDescriptionMapper jobMapper;
    private final ResumeMapper resumeMapper;
    private final MatchResultMapper resultMapper;
    private final MatchWeightMapper weightMapper;
    /** 面试邀约服务：匹配完成后自动触发邀约（失败不影响匹配主流程） */
    private final InterviewInvitationService interviewInvitationService;

    public MatchService(JobDescriptionMapper jobMapper,
                        ResumeMapper resumeMapper,
                        MatchResultMapper resultMapper,
                        MatchWeightMapper weightMapper,
                        InterviewInvitationService interviewInvitationService) {
        this.jobMapper = jobMapper;
        this.resumeMapper = resumeMapper;
        this.resultMapper = resultMapper;
        this.weightMapper = weightMapper;
        this.interviewInvitationService = interviewInvitationService;
    }

    // ==================== 权重配置 ====================

    /** 获取当前用户权重配置（未配置时返回默认值） */
    public MatchWeightRequest getWeights() {
        Long userId = currentUserId();
        MatchWeight stored = findWeight(userId);
        MatchWeightRequest request = new MatchWeightRequest();
        if (stored == null) {
            request.setEducationWeight(DEFAULT_EDUCATION);
            request.setExperienceWeight(DEFAULT_EXPERIENCE);
            request.setSkillWeight(DEFAULT_SKILL);
            request.setDutyWeight(DEFAULT_DUTY);
            request.setRequirementWeight(DEFAULT_REQUIREMENT);
        } else {
            request.setEducationWeight(stored.getEducationWeight());
            request.setExperienceWeight(stored.getExperienceWeight());
            request.setSkillWeight(stored.getSkillWeight());
            request.setDutyWeight(stored.getDutyWeight());
            request.setRequirementWeight(stored.getRequirementWeight());
        }
        return request;
    }

    /** 更新当前用户权重（upsert；非空值覆盖，空值保留原值） */
    public MatchWeightRequest updateWeights(MatchWeightRequest request) {
        Long userId = currentUserId();
        MatchWeightRequest current = getWeights();
        MatchWeightRequest merged = new MatchWeightRequest();
        merged.setEducationWeight(pick(request.getEducationWeight(), current.getEducationWeight()));
        merged.setExperienceWeight(pick(request.getExperienceWeight(), current.getExperienceWeight()));
        merged.setSkillWeight(pick(request.getSkillWeight(), current.getSkillWeight()));
        merged.setDutyWeight(pick(request.getDutyWeight(), current.getDutyWeight()));
        merged.setRequirementWeight(pick(request.getRequirementWeight(), current.getRequirementWeight()));

        // 使用包装类型数组，先判空再参与计算（Integer 参数可能为 null）
        Integer[] values = {merged.getEducationWeight(), merged.getExperienceWeight(), merged.getSkillWeight(),
                merged.getDutyWeight(), merged.getRequirementWeight()};
        int sum = 0;
        for (Integer value : values) {
            if (value == null || value < 0) {
                throw new BusinessException("权重必须是非负整数");
            }
            sum += value;
        }
        if (sum == 0) {
            throw new BusinessException("至少有一个维度的权重要大于 0");
        }

        MatchWeight stored = findWeight(userId);
        LocalDateTime now = LocalDateTime.now();
        try {
            if (stored == null) {
                MatchWeight weight = new MatchWeight();
                weight.setUserId(userId);
                applyWeights(weight, merged);
                weight.setCreateTime(now);
                weight.setUpdateTime(now);
                weightMapper.insert(weight);
            } else {
                applyWeights(stored, merged);
                stored.setUpdateTime(now);
                weightMapper.updateById(stored);
            }
        } catch (DataAccessException e) {
            log.error("更新匹配权重失败 userId={}", userId, e);
            throw new BusinessException("权重保存失败，请稍后重试");
        }
        return merged;
    }

    // ==================== 匹配执行 ====================

    /**
     * 执行匹配：指定 jdId；resumeIds 为空则对当前用户全部已解析简历批量匹配。
     */
    public List<MatchResultVO> run(MatchRunRequest request) {
        Long userId = currentUserId();
        if (request == null || request.getJdId() == null) {
            throw new BusinessException("请选择目标岗位");
        }
        JobDescription jd = requireOwnedJob(request.getJdId(), userId);
        List<Resume> resumes = resolveResumes(userId, request.getResumeIds());
        MatchWeightRequest weights = getWeights();

        List<MatchResultVO> results = new ArrayList<>();
        for (Resume resume : resumes) {
            MatchResult scored = score(resume, jd, weights);
            MatchResult saved = upsert(userId, resume.getId(), jd.getId(), scored);
            // 自动面试邀约：综合评分达到用户阈值（默认 85）时触发；邀约异常绝不影响匹配主流程
            try {
                interviewInvitationService.tryAutoInvite(userId, saved, resume, jd);
            } catch (Exception e) {
                log.warn("自动面试邀约触发失败 matchId={}, error={}", saved.getId(), e.getMessage());
            }
            MatchResultVO vo = MatchResultVO.from(saved);
            vo.setResumeName(displayResumeName(resume));
            vo.setJdTitle(jd.getTitle());
            results.add(vo);
        }
        results.sort(Comparator.comparing((MatchResultVO vo) -> vo.getTotalScore()).reversed());
        return results;
    }

    /** 分页查询匹配结果（可按 JD 过滤，按总分倒序） */
    public PageResult<MatchResultVO> list(Long jdId, int page, int size) {
        Long userId = currentUserId();
        int pageNo = Math.max(page, 1);
        int pageSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);

        QueryWrapper<MatchResult> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId);
        if (jdId != null) {
            wrapper.eq("jd_id", jdId);
        }
        wrapper.orderByDesc("total_score").orderByDesc("update_time").orderByDesc("id");

        try {
            Page<MatchResult> result = resultMapper.selectPage(new Page<>(pageNo, pageSize), wrapper);
            List<MatchResultVO> records = result.getRecords().stream()
                    .map(MatchResultVO::from)
                    .collect(Collectors.toList());
            enrich(records);
            return new PageResult<>(pageNo, pageSize, result.getTotal(), records);
        } catch (DataAccessException e) {
            log.error("查询匹配结果失败 userId={}", userId, e);
            throw new BusinessException("匹配结果查询失败，请稍后重试");
        }
    }

    /** 匹配结果详情 */
    public MatchResultVO detail(Long id) {
        MatchResult result = requireOwnedResult(id, currentUserId());
        MatchResultVO vo = MatchResultVO.from(result);
        enrich(List.of(vo));
        return vo;
    }

    /** 删除单条匹配结果 */
    public void delete(Long id) {
        Long userId = currentUserId();
        requireOwnedResult(id, userId);
        try {
            resultMapper.deleteById(id);
        } catch (DataAccessException e) {
            log.error("删除匹配结果失败 id={}, userId={}", id, userId, e);
            throw new BusinessException("匹配结果删除失败，请稍后重试");
        }
    }

    // ==================== 评分核心 ====================

    /** 计算五个维度得分与总分，并生成匹配点/不匹配点/说明 */
    private MatchResult score(Resume resume, JobDescription jd, MatchWeightRequest weights) {
        List<String> matched = new ArrayList<>();
        List<String> unmatched = new ArrayList<>();

        int educationScore = scoreEducation(resume, jd, matched, unmatched);
        int experienceScore = scoreExperience(resume, jd, matched, unmatched);
        int skillScore = scoreSkills(resume, jd, matched, unmatched);
        int dutyScore = scoreText(jd.getResponsibilities(), dutyTextOf(resume), "岗位职责", matched, unmatched);
        int requirementScore = scoreText(jd.getRequirements(), resume.getRawText(), "任职要求", matched, unmatched);

        int total = weightedTotal(educationScore, experienceScore, skillScore, dutyScore, requirementScore, weights);

        MatchResult result = new MatchResult();
        result.setEducationScore(bd(educationScore));
        result.setExperienceScore(bd(experienceScore));
        result.setSkillScore(bd(skillScore));
        result.setDutyScore(bd(dutyScore));
        result.setRequirementScore(bd(requirementScore));
        result.setTotalScore(bd(total));
        result.setMatchedPoints(matched.isEmpty() ? null : String.join("\n", matched));
        result.setUnmatchedPoints(unmatched.isEmpty() ? null : String.join("\n", unmatched));
        result.setSummary(buildSummary(total, matched, unmatched));
        return result;
    }

    /** 学历评分 */
    private int scoreEducation(Resume resume, JobDescription jd, List<String> matched, List<String> unmatched) {
        int rank = ResumeRuleParser.educationRank(resume.getEducation());
        int required = requiredEducationRank(jd);
        String actualLabel = resume.getEducation() == null ? "未识别" : resume.getEducation();

        if (required == 0) {
            if (rank == 0) {
                unmatched.add("简历未识别到学历信息");
                return 60;
            }
            matched.add("岗位未明确学历要求，简历学历：" + actualLabel);
            return 85;
        }
        if (rank == 0) {
            unmatched.add("简历未识别到学历信息（岗位要求：" + levelName(required) + "）");
            return 40;
        }
        if (rank >= required) {
            matched.add("学历满足要求：简历「" + actualLabel + "」≥ 岗位「" + levelName(required) + "」");
            return 100;
        }
        if (rank == required - 1) {
            unmatched.add("学历略低：简历「" + actualLabel + "」低于岗位「" + levelName(required) + "」");
            return 60;
        }
        unmatched.add("学历不满足：简历「" + actualLabel + "」明显低于岗位「" + levelName(required) + "」");
        return 30;
    }

    /** 工作经验评分 */
    private int scoreExperience(Resume resume, JobDescription jd, List<String> matched, List<String> unmatched) {
        Integer required = requiredYears(jd);
        BigDecimal actual = resume.getWorkYears();

        if (required == null) {
            if (actual == null) {
                unmatched.add("简历未识别到工作年限");
                return 70;
            }
            matched.add("岗位未明确经验年限，简历工作年限约 " + plain(actual) + " 年");
            return actual.compareTo(BigDecimal.ONE) >= 0 ? 85 : 65;
        }
        if (actual == null) {
            unmatched.add("简历未识别到工作年限（岗位要求 " + required + " 年以上）");
            return 40;
        }
        if (actual.compareTo(BigDecimal.valueOf(required)) >= 0) {
            matched.add("工作经验满足：约 " + plain(actual) + " 年 ≥ 要求 " + required + " 年");
            return 100;
        }
        double ratio = required == 0 ? 1 : actual.doubleValue() / required;
        if (ratio >= 0.7) {
            unmatched.add("工作经验略少：约 " + plain(actual) + " 年，岗位要求 " + required + " 年");
            return 70;
        }
        unmatched.add("工作经验不足：约 " + plain(actual) + " 年，岗位要求 " + required + " 年");
        return Math.max(20, (int) Math.round(ratio * 100));
    }

    /** 核心技能评分：岗位技能集合被简历覆盖的比例 */
    private int scoreSkills(Resume resume, JobDescription jd, List<String> matched, List<String> unmatched) {
        Set<String> jdSkills = new LinkedHashSet<>();
        jdSkills.addAll(SkillDictionary.fromSkillLine(jd.getKeywords()));
        jdSkills.addAll(SkillDictionary.detect(joinText(jd.getRequirements(), jd.getResponsibilities(), jd.getRawContent())));

        Set<String> resumeSkills = new LinkedHashSet<>();
        resumeSkills.addAll(SkillDictionary.fromSkillLine(resume.getSkills()));
        resumeSkills.addAll(SkillDictionary.detect(resume.getRawText()));

        if (jdSkills.isEmpty()) {
            if (resumeSkills.isEmpty()) {
                unmatched.add("简历未识别到技能信息");
                return 50;
            }
            matched.add("简历技能：" + String.join("、", limit(resumeSkills, 8)));
            return 70;
        }

        Set<String> resumeLower = resumeSkills.stream()
                .map(s -> s.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        List<String> hit = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String skill : jdSkills) {
            if (resumeLower.contains(skill.toLowerCase(Locale.ROOT))) {
                hit.add(skill);
            } else {
                missing.add(skill);
            }
        }

        if (!hit.isEmpty()) {
            matched.add("掌握核心技能：" + String.join("、", limit(hit, 10)));
        }
        if (!missing.isEmpty()) {
            unmatched.add("缺少技能：" + String.join("、", limit(missing, 10)));
        }
        return (int) Math.round(100.0 * hit.size() / jdSkills.size());
    }

    /** 文本相似度维度：岗位未提供该段文本时给中性分 70 */
    private int scoreText(String jdText, String resumeText, String label,
                          List<String> matched, List<String> unmatched) {
        if (jdText == null || jdText.isBlank()) {
            return 70;
        }
        int score = TextSimilarity.f1(jdText, resumeText);
        if (score >= 60) {
            matched.add(label + "契合度较高（" + score + " 分）");
        } else {
            unmatched.add(label + "契合度偏低（" + score + " 分）");
        }
        return score;
    }

    /** 加权总分：sum(维度分 × 权重) / sum(权重)，结果四舍五入到整数 */
    private int weightedTotal(int education, int experience, int skill, int duty, int requirement,
                              MatchWeightRequest weights) {
        int[] scores = {education, experience, skill, duty, requirement};
        int[] values = {
                nz(weights.getEducationWeight(), DEFAULT_EDUCATION),
                nz(weights.getExperienceWeight(), DEFAULT_EXPERIENCE),
                nz(weights.getSkillWeight(), DEFAULT_SKILL),
                nz(weights.getDutyWeight(), DEFAULT_DUTY),
                nz(weights.getRequirementWeight(), DEFAULT_REQUIREMENT)
        };
        int sumWeight = 0;
        double weighted = 0;
        for (int i = 0; i < scores.length; i++) {
            sumWeight += values[i];
            weighted += (double) scores[i] * values[i];
        }
        if (sumWeight <= 0) {
            throw new BusinessException("权重配置无效：至少一个维度权重要大于 0");
        }
        int total = (int) Math.round(weighted / sumWeight);
        return Math.max(0, Math.min(100, total));
    }

    private String buildSummary(int total, List<String> matched, List<String> unmatched) {
        StringBuilder summary = new StringBuilder("综合匹配度 ").append(total).append(" 分。");
        if (!matched.isEmpty()) {
            summary.append("主要优势：").append(String.join("；", limit(matched, 3))).append("。");
        }
        if (!unmatched.isEmpty()) {
            summary.append("主要不足：").append(String.join("；", limit(unmatched, 3))).append("。");
        }
        return summary.toString();
    }

    // ==================== 岗位要求解析 ====================

    /** 从 JD 文本解析学历要求档位（0=未要求） */
    private int requiredEducationRank(JobDescription jd) {
        String text = joinText(jd.getRequirements(), jd.getRawContent(), jd.getResponsibilities());
        if (text.isBlank()) {
            return 0;
        }
        Matcher strict = EDUCATION_STRICT.matcher(text);
        if (strict.find()) {
            return ResumeRuleParser.educationRank(strict.group(1));
        }
        Matcher any = EDUCATION_ANY.matcher(text);
        return any.find() ? ResumeRuleParser.educationRank(any.group(1)) : 0;
    }

    /** 从 JD 文本解析经验年限要求（null=未要求） */
    private Integer requiredYears(JobDescription jd) {
        String text = joinText(jd.getRequirements(), jd.getRawContent());
        if (text.isBlank()) {
            return null;
        }
        for (Pattern pattern : EXPERIENCE_PATTERNS) {
            Matcher matcher = pattern.matcher(text);
            if (matcher.find()) {
                try {
                    return Integer.parseInt(matcher.group(1));
                } catch (NumberFormatException ignored) {
                    // 尝试下一个模式
                }
            }
        }
        return null;
    }

    // ==================== 结果落库与查询辅助 ====================

    /** 按 (resume_id, jd_id) upsert */
    private MatchResult upsert(Long userId, Long resumeId, Long jdId, MatchResult scored) {
        MatchResult existing;
        try {
            existing = resultMapper.selectOne(new QueryWrapper<MatchResult>()
                    .eq("resume_id", resumeId)
                    .eq("jd_id", jdId));
        } catch (DataAccessException e) {
            log.error("查询已有匹配结果失败 resumeId={}, jdId={}", resumeId, jdId, e);
            throw new BusinessException("匹配结果保存失败，请稍后重试");
        }

        LocalDateTime now = LocalDateTime.now();
        scored.setUserId(userId);
        scored.setResumeId(resumeId);
        scored.setJdId(jdId);
        scored.setUpdateTime(now);
        try {
            if (existing == null) {
                scored.setCreateTime(now);
                resultMapper.insert(scored);
            } else {
                scored.setId(existing.getId());
                scored.setCreateTime(existing.getCreateTime());
                resultMapper.updateById(scored);
            }
        } catch (DataAccessException e) {
            log.error("保存匹配结果失败 resumeId={}, jdId={}", resumeId, jdId, e);
            throw new BusinessException("匹配结果保存失败，请稍后重试");
        }
        return scored;
    }

    /** 解析待匹配简历：显式指定则逐个校验归属与解析状态；否则取当前用户全部已解析成功简历 */
    private List<Resume> resolveResumes(Long userId, List<Long> resumeIds) {
        if (resumeIds != null && !resumeIds.isEmpty()) {
            List<Resume> resumes = new ArrayList<>();
            for (Long id : resumeIds) {
                Resume resume = requireOwnedResume(id, userId);
                if (!Resume.STATUS_SUCCESS.equals(resume.getParseStatus())) {
                    throw new BusinessException("简历「" + displayResumeName(resume) + "」尚未解析成功，无法匹配");
                }
                resumes.add(resume);
            }
            return resumes;
        }
        try {
            List<Resume> resumes = resumeMapper.selectList(new QueryWrapper<Resume>()
                    .eq("user_id", userId)
                    .eq("parse_status", Resume.STATUS_SUCCESS)
                    .orderByDesc("create_time"));
            if (resumes.isEmpty()) {
                throw new BusinessException("暂无已解析成功的简历，请先上传简历");
            }
            return resumes;
        } catch (DataAccessException e) {
            log.error("查询简历失败 userId={}", userId, e);
            throw new BusinessException("简历查询失败，请稍后重试");
        }
    }

    /** 批量补齐结果里的简历姓名与岗位名称 */
    private void enrich(List<MatchResultVO> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        Set<Long> resumeIds = records.stream().map(MatchResultVO::getResumeId).collect(Collectors.toSet());
        Set<Long> jdIds = records.stream().map(MatchResultVO::getJdId).collect(Collectors.toSet());
        Map<Long, String> resumeNames = new HashMap<>();
        Map<Long, String> jdTitles = new HashMap<>();
        try {
            if (!resumeIds.isEmpty()) {
                for (Resume resume : resumeMapper.selectBatchIds(resumeIds)) {
                    resumeNames.put(resume.getId(), displayResumeName(resume));
                }
            }
            if (!jdIds.isEmpty()) {
                for (JobDescription jd : jobMapper.selectBatchIds(jdIds)) {
                    jdTitles.put(jd.getId(), jd.getTitle());
                }
            }
        } catch (DataAccessException e) {
            log.warn("补齐匹配结果关联信息失败: {}", e.getMessage());
        }
        for (MatchResultVO vo : records) {
            vo.setResumeName(resumeNames.getOrDefault(vo.getResumeId(), "简历#" + vo.getResumeId()));
            vo.setJdTitle(jdTitles.getOrDefault(vo.getJdId(), "岗位#" + vo.getJdId()));
        }
    }

    // ==================== 基础辅助 ====================

    private MatchWeight findWeight(Long userId) {
        try {
            return weightMapper.selectOne(new QueryWrapper<MatchWeight>().eq("user_id", userId).last("limit 1"));
        } catch (DataAccessException e) {
            log.error("查询匹配权重失败 userId={}", userId, e);
            throw new BusinessException("权重查询失败，请稍后重试");
        }
    }

    private void applyWeights(MatchWeight target, MatchWeightRequest source) {
        target.setEducationWeight(source.getEducationWeight());
        target.setExperienceWeight(source.getExperienceWeight());
        target.setSkillWeight(source.getSkillWeight());
        target.setDutyWeight(source.getDutyWeight());
        target.setRequirementWeight(source.getRequirementWeight());
    }

    private Long currentUserId() {
        Long userId = CurrentUserHolder.getUserId();
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        return userId;
    }

    private JobDescription requireOwnedJob(Long id, Long userId) {
        JobDescription jd;
        try {
            jd = jobMapper.selectById(id);
        } catch (DataAccessException e) {
            log.error("查询 JD 失败 id={}", id, e);
            throw new BusinessException("JD 查询失败，请稍后重试");
        }
        if (jd == null) {
            throw new BusinessException("JD 不存在");
        }
        if (!userId.equals(jd.getUserId())) {
            throw new BusinessException(403, "无权访问该 JD");
        }
        return jd;
    }

    private Resume requireOwnedResume(Long id, Long userId) {
        if (id == null) {
            throw new BusinessException("简历 id 不能为空");
        }
        Resume resume;
        try {
            resume = resumeMapper.selectById(id);
        } catch (DataAccessException e) {
            log.error("查询简历失败 id={}", id, e);
            throw new BusinessException("简历查询失败，请稍后重试");
        }
        if (resume == null) {
            throw new BusinessException("简历不存在");
        }
        if (!userId.equals(resume.getUserId())) {
            throw new BusinessException(403, "无权访问该简历");
        }
        return resume;
    }

    private MatchResult requireOwnedResult(Long id, Long userId) {
        if (id == null) {
            throw new BusinessException("匹配结果 id 不能为空");
        }
        MatchResult result;
        try {
            result = resultMapper.selectById(id);
        } catch (DataAccessException e) {
            log.error("查询匹配结果失败 id={}", id, e);
            throw new BusinessException("匹配结果查询失败，请稍后重试");
        }
        if (result == null) {
            throw new BusinessException("匹配结果不存在");
        }
        if (!userId.equals(result.getUserId())) {
            throw new BusinessException(403, "无权访问该匹配结果");
        }
        return result;
    }

    private String displayResumeName(Resume resume) {
        if (resume.getName() != null && !resume.getName().isBlank()) {
            return resume.getName();
        }
        return resume.getFileName() == null ? "未命名简历" : resume.getFileName();
    }

    private String dutyTextOf(Resume resume) {
        if (resume.getWorkExperience() != null && !resume.getWorkExperience().isBlank()) {
            return resume.getWorkExperience();
        }
        return resume.getRawText();
    }

    private String joinText(String... parts) {
        StringBuilder builder = new StringBuilder();
        for (String part : parts) {
            if (part != null && !part.isBlank()) {
                builder.append(part).append('\n');
            }
        }
        return builder.toString();
    }

    private List<String> limit(List<String> source, int max) {
        return source.size() <= max ? source : source.subList(0, max);
    }

    private List<String> limit(Set<String> source, int max) {
        return limit(new ArrayList<>(source), max);
    }

    private Integer pick(Integer value, Integer fallback) {
        return value != null ? value : fallback;
    }

    private int nz(Integer value, int fallback) {
        return value == null ? fallback : value;
    }

    private BigDecimal bd(int value) {
        return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP);
    }

    private String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private String levelName(int rank) {
        return switch (rank) {
            case 5 -> "博士";
            case 4 -> "硕士";
            case 3 -> "本科";
            case 2 -> "大专";
            case 1 -> "高中";
            default -> "不限";
        };
    }
}
