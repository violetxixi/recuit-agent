package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.common.api.PageResult;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.common.security.SecurityUtils;
import com.recruit.common.util.JsonUtil;
import com.recruit.common.util.MaskUtil;
import com.recruit.domain.dto.MatchDtos;
import com.recruit.domain.entity.Candidate;
import com.recruit.domain.entity.JdSetting;
import com.recruit.domain.entity.Job;
import com.recruit.domain.entity.MatchRecord;
import com.recruit.domain.entity.PromptTemplate;
import com.recruit.domain.entity.Resume;
import com.recruit.domain.enums.MatchDecision;
import com.recruit.infra.llm.LlmClient;
import com.recruit.infra.mapper.CandidateMapper;
import com.recruit.infra.mapper.JdSettingMapper;
import com.recruit.infra.mapper.JobMapper;
import com.recruit.infra.mapper.MatchMapper;
import com.recruit.infra.mapper.PromptTemplateMapper;
import com.recruit.infra.mapper.ResumeMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * JD 匹配：硬门槛 + 五维加权评分 + 证据 + 人工决策。
 * LLM 不可用时降级为规则评分，结果标记 degraded。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MatchService {

    private final MatchMapper matchMapper;
    private final ResumeMapper resumeMapper;
    private final CandidateMapper candidateMapper;
    private final JobMapper jobMapper;
    private final JdSettingMapper jdSettingMapper;
    private final PromptTemplateMapper promptTemplateMapper;
    private final ConfigService configService;
    private final LlmClient llmClient;
    private final DataScopeService dataScopeService;

    @Transactional
    public MatchDtos.MatchTaskVO run(MatchDtos.MatchRunRequest request) {
        Job job = jobMapper.selectById(request.jobId());
        if (job == null) {
            throw new BizException(ErrorCode.RECRUIT_JOB_NOT_FOUND);
        }
        JdSetting setting = jdSettingMapper.selectOne(new LambdaQueryWrapper<JdSetting>()
                .eq(JdSetting::getJobId, job.getId()).eq(JdSetting::getDelFlag, "0").last("LIMIT 1"));

        List<Long> matchIds = new ArrayList<>();
        for (Long resumeId : request.resumeIds()) {
            Resume resume = resumeMapper.selectById(resumeId);
            if (resume == null) {
                continue;
            }
            String inputHash = MaskUtil.sha256((resume.getTextHash() == null ? "" : resume.getTextHash())
                    + "|" + job.getJdText() + "|" + job.getVersion());
            MatchRecord existing = matchMapper.selectOne(new LambdaQueryWrapper<MatchRecord>()
                    .eq(MatchRecord::getInputHash, inputHash)
                    .eq(MatchRecord::getDelFlag, "0")
                    .last("LIMIT 1"));
            if (existing != null && !request.force()) {
                matchIds.add(existing.getId());
                continue;
            }
            MatchRecord record = score(resume, job, setting, inputHash);
            matchMapper.insert(record);
            matchIds.add(record.getId());
        }
        return new MatchDtos.MatchTaskVO(List.of(), matchIds, "SUCCESS");
    }

    private MatchRecord score(Resume resume, Job job, JdSetting setting, String inputHash) {
        long start = System.currentTimeMillis();
        List<String> resumeSkills = parseStrings(resume.getSkillTags());
        List<String> requiredSkills = setting == null ? parseStrings(job.getRequirementsJson(), "skills")
                : parseStrings(setting.getSkillsRequired());
        String resumeText = resume.getRawText() == null ? "" : resume.getRawText();
        String jdText = job.getJdText() == null ? "" : job.getJdText();

        int skillScore = skillScore(requiredSkills, resumeSkills, resumeText);
        Candidate candidate = candidateMapper.selectById(resume.getCandidateId());
        int experienceScore = experienceScore(candidate, setting);
        int educationScore = educationScore(candidate, setting);
        int projectScore = projectScore(resume);
        int stabilityScore = stabilityScore(resume);

        double wSkill = configService.getDouble("match.weight.skill", 0.35);
        double wExp = configService.getDouble("match.weight.experience", 0.30);
        double wEdu = configService.getDouble("match.weight.education", 0.15);
        double wProj = configService.getDouble("match.weight.project", 0.10);
        double wStab = configService.getDouble("match.weight.stability", 0.10);

        List<Map<String, Object>> dimensions = new ArrayList<>();
        dimensions.add(dimension("SKILL", "技能匹配", skillScore, wSkill));
        dimensions.add(dimension("EXPERIENCE", "经验匹配", experienceScore, wExp));
        dimensions.add(dimension("EDUCATION", "学历匹配", educationScore, wEdu));
        dimensions.add(dimension("PROJECT", "项目匹配", projectScore, wProj));
        dimensions.add(dimension("STABILITY", "稳定性", stabilityScore, wStab));

        List<String> strengths = new ArrayList<>();
        List<String> gaps = new ArrayList<>();
        List<Map<String, Object>> evidence = new ArrayList<>();
        for (String skill : requiredSkills) {
            boolean hit = resumeSkills.stream().anyMatch(s -> s.equalsIgnoreCase(skill))
                    || resumeText.toLowerCase(Locale.ROOT).contains(skill.toLowerCase(Locale.ROOT));
            if (hit) {
                evidence.add(evidence("skill", "命中技能：" + skill, "RESUME"));
            } else {
                gaps.add("缺少岗位要求技能：" + skill);
            }
        }
        if (experienceScore >= 80) {
            strengths.add("工作经验满足岗位要求");
        } else {
            gaps.add("工作经验低于岗位门槛");
        }
        if (skillScore >= 80) {
            strengths.add("核心技能覆盖度高");
        }

        double score = skillScore * wSkill + experienceScore * wExp + educationScore * wEdu
                + projectScore * wProj + stabilityScore * wStab;
        int advance = configService.getInt("match.threshold.advance", 80);
        int reject = configService.getInt("match.threshold.reject", 60);
        String conclusion = score >= advance ? "RECOMMEND" : score < reject ? "NOT_RECOMMEND" : "HOLD";

        String model = "rule-based";
        String promptVersion = "MATCH_SCORE@v1.0.0";
        boolean degraded = true;

        PromptTemplate prompt = promptTemplateMapper.selectOne(new LambdaQueryWrapper<PromptTemplate>()
                .eq(PromptTemplate::getScene, "MATCH_SCORE").eq(PromptTemplate::getStatus, "ACTIVE")
                .orderByDesc(PromptTemplate::getId).last("LIMIT 1"));
        if (llmClient.available() && prompt != null) {
            promptVersion = prompt.getTemplateCode() + "@" + prompt.getVersion();
            String userPrompt = prompt.getUserPrompt()
                    .replace("${jdText}", truncate(jdText, 6000))
                    .replace("${resumeText}", truncate(resumeText, 8000));
            Optional<String> json = llmClient.completeJson(prompt.getSystemPrompt(), userPrompt);
            if (json.isPresent()) {
                Optional<LlmScore> llmScore = parseLlm(json.get());
                if (llmScore.isPresent()) {
                    LlmScore value = llmScore.get();
                    applyLlmDimensions(dimensions, value.dimensionScores);
                    score = value.weighted(dimensions);
                    conclusion = score >= advance ? "RECOMMEND" : score < reject ? "NOT_RECOMMEND" : "HOLD";
                    strengths.clear();
                    strengths.addAll(value.strengths);
                    gaps.clear();
                    gaps.addAll(value.gaps);
                    evidence.addAll(value.evidence);
                    model = llmClient.model();
                    degraded = false;
                }
            }
        }

        MatchRecord record = new MatchRecord();
        record.setResumeId(resume.getId());
        record.setCandidateId(resume.getCandidateId());
        record.setJobId(job.getId());
        record.setJdVersion(job.getVersion());
        record.setMatchScore(BigDecimal.valueOf(score).setScale(2, RoundingMode.HALF_UP));
        record.setAiConclusion(conclusion);
        record.setDimensionJson(JsonUtil.safeJson(dimensions));
        record.setEvidenceJson(JsonUtil.safeJson(evidence));
        record.setStrengthsJson(JsonUtil.safeJson(strengths));
        record.setGapsJson(JsonUtil.safeJson(gaps));
        record.setDecision(MatchDecision.PENDING.name());
        record.setOverrideFlag("0");
        record.setModelName(model);
        record.setPromptVersion(promptVersion);
        record.setInputHash(inputHash);
        record.setDegraded(degraded ? "1" : "0");
        record.setElapsedMs((int) (System.currentTimeMillis() - start));
        record.setVersion(0);
        return record;
    }

    @Transactional
    public MatchDtos.MatchVO decide(Long matchId, MatchDtos.DecisionRequest request) {
        MatchRecord record = requireMatch(matchId);
        MatchDecision decision;
        try {
            decision = MatchDecision.valueOf(request.decision());
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "非法的决策值");
        }
        if (decision == MatchDecision.PENDING || decision == MatchDecision.INVALID) {
            throw new BizException(ErrorCode.BAD_REQUEST, "决策值必须为 ADVANCE/HOLD/REJECT");
        }
        boolean contradicts = ("RECOMMEND".equals(record.getAiConclusion()) && decision == MatchDecision.REJECT)
                || ("NOT_RECOMMEND".equals(record.getAiConclusion()) && decision == MatchDecision.ADVANCE);
        if (contradicts && !SecurityUtils.hasPermission("recruit:match:override")) {
            throw new BizException(ErrorCode.FORBIDDEN, "覆盖 AI 结论需要覆盖权限");
        }
        if (!StringUtils.hasText(request.reason()) && decision != MatchDecision.HOLD) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请填写决策理由");
        }
        record.setDecision(decision.name());
        record.setDecisionReason(request.reason());
        record.setOverrideFlag(contradicts ? "1" : "0");
        record.setDecisionBy(SecurityUtils.userId());
        record.setDecisionTime(LocalDateTime.now());
        matchMapper.updateById(record);

        if (decision == MatchDecision.ADVANCE) {
            Candidate candidate = candidateMapper.selectById(record.getCandidateId());
            if (candidate != null) {
                candidate.setStatus("SCREENING");
                candidateMapper.updateById(candidate);
            }
        }
        return toVo(record);
    }

    public PageResult<MatchDtos.MatchVO> page(Long jobId, String decision, int pageNum, int pageSize) {
        LambdaQueryWrapper<MatchRecord> wrapper = new LambdaQueryWrapper<MatchRecord>()
                .eq(MatchRecord::getDelFlag, "0")
                .eq(jobId != null, MatchRecord::getJobId, jobId)
                .eq(StringUtils.hasText(decision), MatchRecord::getDecision, decision)
                .orderByDesc(MatchRecord::getId);
        dataScopeService.applyByCandidate(wrapper, MatchRecord::getCandidateId);
        Page<MatchRecord> page = matchMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return PageResult.of(page.getRecords().stream().map(this::toVo).toList(),
                page.getTotal(), pageNum, pageSize);
    }

    public MatchDtos.MatchDetailVO detail(Long matchId) {
        MatchRecord record = requireMatch(matchId);
        Candidate candidate = candidateMapper.selectById(record.getCandidateId());
        Job job = jobMapper.selectById(record.getJobId());
        Resume resume = resumeMapper.selectById(record.getResumeId());
        List<MatchDtos.DimensionVO> dimensions = new ArrayList<>();
        for (Map<String, Object> item : JsonUtil.toMapList(record.getDimensionJson())) {
            dimensions.add(new MatchDtos.DimensionVO(
                    str(item.get("code")), str(item.get("name")),
                    intValue(item.get("score")), doubleValue(item.get("weight")),
                    (int) JsonUtil.toMapList(record.getEvidenceJson()).stream()
                            .filter(e -> String.valueOf(e.get("field")).startsWith("skill")).count()));
        }
        List<MatchDtos.EvidenceVO> evidence = JsonUtil.toMapList(record.getEvidenceJson()).stream()
                .map(m -> new MatchDtos.EvidenceVO(str(m.get("field")), str(m.get("text")),
                        str(m.get("source")), m.get("offset") instanceof Number n ? n.intValue() : null))
                .toList();
        return new MatchDtos.MatchDetailVO(record.getId(),
                candidate == null ? null : candidate.getName(),
                job == null ? null : job.getTitle(),
                record.getMatchScore(), record.getAiConclusion(), dimensions,
                parseStrings(record.getStrengthsJson()), parseStrings(record.getGapsJson()), evidence,
                record.getDecision(), record.getDecisionReason(), "1".equals(record.getOverrideFlag()),
                record.getModelName(), record.getPromptVersion(), "1".equals(record.getDegraded()),
                record.getElapsedMs(), resume == null ? "" : shortSummary(resume.getRawText()),
                record.getCreateTime());
    }

    public MatchRecord requireMatch(Long matchId) {
        MatchRecord record = matchMapper.selectById(matchId);
        if (record == null || !"0".equals(record.getDelFlag())) {
            throw new BizException(ErrorCode.RECRUIT_MATCH_NOT_FOUND);
        }
        dataScopeService.assertCandidate(record.getCandidateId());
        return record;
    }

    private int skillScore(List<String> required, List<String> resumeSkills, String text) {
        if (required.isEmpty()) {
            return 70;
        }
        long hit = required.stream().filter(skill -> resumeSkills.stream().anyMatch(s -> s.equalsIgnoreCase(skill))
                || text.toLowerCase(Locale.ROOT).contains(skill.toLowerCase(Locale.ROOT))).count();
        return (int) Math.round(40 + 60.0 * hit / required.size());
    }

    private int experienceScore(Candidate candidate, JdSetting setting) {
        double minYears = setting == null || setting.getMinYears() == null ? 3 : setting.getMinYears().doubleValue();
        double actual = candidate == null || candidate.getYearsOfExperience() == null
                ? 0 : candidate.getYearsOfExperience().doubleValue();
        if (actual <= 0) {
            return 55;
        }
        return (int) Math.min(100, Math.round(actual / minYears * 90));
    }

    private int educationScore(Candidate candidate, JdSetting setting) {
        Map<String, Integer> rank = Map.of("博士", 4, "硕士", 3, "本科", 2, "大专", 1, "专科", 1);
        String required = setting == null ? "本科" : setting.getDegreeRequired();
        int requiredRank = rank.getOrDefault(required == null ? "本科" : required, 2);
        int actualRank = candidate == null ? 0
                : rank.getOrDefault(candidate.getHighestDegree() == null ? "" : candidate.getHighestDegree(), 0);
        if (actualRank == 0) {
            return 55;
        }
        return actualRank >= requiredRank ? 90 : 50;
    }

    private int projectScore(Resume resume) {
        int count = JsonUtil.toMapList(resume.getProjectJson()).size();
        return count == 0 ? 60 : Math.min(92, 72 + count * 6);
    }

    private int stabilityScore(Resume resume) {
        int workCount = JsonUtil.toMapList(resume.getWorkJson()).size();
        return workCount <= 1 ? 80 : Math.max(60, 90 - (workCount - 1) * 5);
    }

    private Map<String, Object> dimension(String code, String name, int score, double weight) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("code", code);
        map.put("name", name);
        map.put("score", score);
        map.put("weight", weight);
        return map;
    }

    private Map<String, Object> evidence(String field, String text, String source) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("field", field);
        map.put("text", text);
        map.put("source", source);
        map.put("offset", 0);
        return map;
    }

    private Optional<LlmScore> parseLlm(String json) {
        Map<String, Object> map;
        try {
            map = JsonUtil.toMap(json);
        } catch (Exception e) {
            return Optional.empty();
        }
        if (map.isEmpty()) {
            return Optional.empty();
        }
        LlmScore score = new LlmScore();
        Object dimensions = map.get("dimensions");
        if (dimensions instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> dimension) {
                    String code = String.valueOf(dimension.get("code"));
                    Object value = dimension.get("score");
                    if (value instanceof Number number) {
                        score.dimensionScores.put(code, number.intValue());
                    }
                }
            }
        }
        if (score.dimensionScores.isEmpty()) {
            return Optional.empty();
        }
        score.strengths.addAll(parseObjectList(map.get("strengths")));
        score.gaps.addAll(parseObjectList(map.get("gaps")));
        Object evidenceObj = map.get("evidence");
        if (evidenceObj instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> e) {
                    score.evidence.add(evidence(str(e.get("field")), str(e.get("text")), str(e.get("source"))));
                }
            }
        }
        return Optional.of(score);
    }

    private void applyLlmDimensions(List<Map<String, Object>> dimensions, Map<String, Integer> scores) {
        for (Map<String, Object> dimension : dimensions) {
            Integer score = scores.get(String.valueOf(dimension.get("code")));
            if (score != null) {
                dimension.put("score", Math.max(0, Math.min(100, score)));
            }
        }
    }

    private MatchDtos.MatchVO toVo(MatchRecord record) {
        Candidate candidate = candidateMapper.selectById(record.getCandidateId());
        Job job = jobMapper.selectById(record.getJobId());
        return new MatchDtos.MatchVO(record.getId(), record.getResumeId(), record.getCandidateId(),
                candidate == null ? null : candidate.getName(), record.getJobId(),
                job == null ? null : job.getTitle(), record.getMatchScore(), record.getAiConclusion(),
                record.getDecision(), record.getDecisionReason(), "1".equals(record.getDegraded()),
                record.getCreateTime());
    }

    private List<String> parseStrings(String json) {
        return parseStrings(json, null);
    }

    private List<String> parseStrings(String json, String key) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            if (key != null) {
                Map<String, Object> map = JsonUtil.toMap(json);
                Object value = map.get(key);
                if (value instanceof List<?> list) {
                    return list.stream().map(String::valueOf).toList();
                }
                return List.of();
            }
            List<Object> raw = JsonUtil.mapper().readValue(json,
                    new com.fasterxml.jackson.core.type.TypeReference<List<Object>>() {
                    });
            List<String> result = new ArrayList<>();
            for (Object item : raw) {
                if (item instanceof Map<?, ?> m) {
                    Object name = m.get("name");
                    if (name != null) {
                        result.add(String.valueOf(name));
                    }
                } else if (item != null) {
                    result.add(String.valueOf(item));
                }
            }
            return result;
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<String> parseObjectList(Object value) {
        if (value instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return List.of();
    }

    private String shortSummary(String text) {
        if (text == null) {
            return "";
        }
        String normalized = text.replaceAll("\\s+", " ").trim();
        return normalized.length() > 300 ? normalized.substring(0, 300) + "..." : normalized;
    }

    private String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private int intValue(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    private double doubleValue(Object value) {
        return value instanceof Number number ? number.doubleValue() : 0;
    }

    private String truncate(String text, int max) {
        return text == null || text.length() <= max ? text : text.substring(0, max);
    }

    private static final class LlmScore {
        private final Map<String, Integer> dimensionScores = new LinkedHashMap<>();
        private final List<String> strengths = new ArrayList<>();
        private final List<String> gaps = new ArrayList<>();
        private final List<Map<String, Object>> evidence = new ArrayList<>();

        private double weighted(List<Map<String, Object>> dimensions) {
            double total = 0;
            for (Map<String, Object> dimension : dimensions) {
                total += intOf(dimension.get("score")) * doubleOf(dimension.get("weight"));
            }
            return total;
        }

        private int intOf(Object value) {
            return value instanceof Number number ? number.intValue() : 0;
        }

        private double doubleOf(Object value) {
            return value instanceof Number number ? number.doubleValue() : 0;
        }
    }
}
