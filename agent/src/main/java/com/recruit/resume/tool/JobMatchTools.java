package com.recruit.resume.tool;

import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.PageResult;
import com.recruit.resume.dto.JobVO;
import com.recruit.resume.dto.MatchResultVO;
import com.recruit.resume.dto.MatchRunRequest;
import com.recruit.resume.service.JobDescriptionService;
import com.recruit.resume.service.MatchService;
import com.recruit.tool.support.AgentToolExecutor;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 供聊天 Agent 调用的「岗位 / 匹配」工具集。
 * <p>
 * 查询类：岗位列表、匹配结果列表（只读）；
 * 执行类：{@link MatchService#run} 对应 {@code runResumeMatch}，属于写操作，需用户确认后执行。
 * <p>
 * 返回值协议与其他工具一致：
 * <pre>
 * 成功：{ "success": true,  "data": { ... } }
 * 失败：{ "success": false, "message": "可读错误原因" }
 * </pre>
 * 权限：所有查询按当前登录用户隔离，工具不接收 userId；单次最多返回 50 条。
 */
@Component
public class JobMatchTools {

    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 50;
    /** 匹配总结最大展示长度，避免列表返回体过大 */
    private static final int SUMMARY_PREVIEW_CHARS = 300;
    private static final int READ_TIMEOUT_SECONDS = 10;
    private static final int READ_ATTEMPTS = 2;
    /** 匹配为写操作：内部会落库，评分达阈值时还会触发面试邀约（含发信），超时放宽 */
    private static final int MATCH_TIMEOUT_SECONDS = 60;

    private final JobDescriptionService jobDescriptionService;
    private final MatchService matchService;
    private final AgentToolExecutor executor;

    public JobMatchTools(JobDescriptionService jobDescriptionService,
                         MatchService matchService,
                         AgentToolExecutor executor) {
        this.jobDescriptionService = jobDescriptionService;
        this.matchService = matchService;
        this.executor = executor;
    }

    // ==================== Agent 工具方法 ====================

    /**
     * 查询岗位 JD 列表。
     * <p>
     * 使用示例：
     * <ul>
     *   <li>「我现在有哪些在招岗位？」→ keyword=null</li>
     *   <li>「Java 开发的岗位 JD 是什么？」→ keyword=Java（再按返回的 id 追问详情）</li>
     * </ul>
     */
    @Tool(name = "listJobs", value = "查询当前登录用户的岗位（JD）列表，支持按关键词匹配岗位名称/技能关键词，"
            + "返回岗位 id、名称、部门、薪资范围与更新时间摘要。需要岗位 id 时先调用本工具。")
    public String listJobs(
            @P("关键词，匹配岗位名称/技能关键词；留空表示不过滤") String keyword,
            @P("最多返回条数，默认 10，最大 50") Integer limit) {
        return executor.execute("listJobs", READ_TIMEOUT_SECONDS, READ_ATTEMPTS, () -> {
            PageResult<JobVO> page = jobDescriptionService.list(keyword, 1, normalizeLimit(limit));
            List<Map<String, Object>> records = new ArrayList<>();
            for (JobVO item : page.getRecords()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", item.getId());
                row.put("title", item.getTitle());
                row.put("department", item.getDepartment());
                row.put("salaryRange", item.getSalaryRange());
                row.put("keywords", item.getKeywords());
                row.put("sourceType", item.getSourceType());
                row.put("updateTime", text(item.getUpdateTime()));
                records.add(row);
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("total", page.getTotal());
            data.put("count", records.size());
            data.put("records", records);
            return data;
        });
    }

    /**
     * 查询简历-岗位匹配结果列表。
     * <p>
     * 使用示例：「最近的匹配结果怎么样？」「这个岗位匹配到哪些人？」→ jdId 取自 listJobs。
     */
    @Tool(name = "listMatchResults", value = "查询当前登录用户的简历-岗位匹配结果（按总分倒序），可按岗位 id 过滤；"
            + "返回匹配 id、简历、岗位、总分、五维得分（学历/经验/技能/职责/任职要求）与总结摘要。"
            + "只读查询，不会触发新的匹配计算。")
    public String listMatchResults(
            @P("岗位 id，仅看某个岗位的匹配结果；留空表示全部（可先用 listJobs 获取）") Long jdId,
            @P("最多返回条数，默认 10，最大 50") Integer limit) {
        return executor.execute("listMatchResults", READ_TIMEOUT_SECONDS, READ_ATTEMPTS, () -> {
            Long safeJdId = requirePositiveIdIfPresent(jdId, "岗位 id");
            PageResult<MatchResultVO> page = matchService.list(safeJdId, 1, normalizeLimit(limit));
            List<Map<String, Object>> records = new ArrayList<>();
            for (MatchResultVO item : page.getRecords()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", item.getId());
                row.put("resumeId", item.getResumeId());
                row.put("resumeName", item.getResumeName());
                row.put("jdId", item.getJdId());
                row.put("jdTitle", item.getJdTitle());
                row.put("totalScore", item.getTotalScore());
                row.put("educationScore", item.getEducationScore());
                row.put("experienceScore", item.getExperienceScore());
                row.put("skillScore", item.getSkillScore());
                row.put("dutyScore", item.getDutyScore());
                row.put("requirementScore", item.getRequirementScore());
                row.put("summary", abbreviate(item.getSummary()));
                row.put("updateTime", text(item.getUpdateTime()));
                records.add(row);
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("total", page.getTotal());
            data.put("count", records.size());
            data.put("records", records);
            return data;
        });
    }

    /**
     * 对指定岗位执行简历-岗位匹配度分析（写操作）。
     * <p>
     * 使用示例：
     * <ul>
     *   <li>「把第 3 份简历和 Java 开发岗位做个匹配分析」→ jdId 取自 listJobs，resumeIds=3</li>
     *   <li>「用这个岗位把全部简历跑一遍匹配」→ resumeIds 留空</li>
     * </ul>
     * 结果会按 (简历, 岗位) upsert 落库；综合评分达到用户阈值时由系统自动发起面试邀约。
     */
    @Tool(name = "runResumeMatch", value = "对指定岗位执行简历-岗位匹配度分析：按学历/工作经验/核心技能/岗位职责/任职要求五个维度打分，"
            + "按用户配置的权重加权得到总分，结果落库并按总分倒序返回匹配点与不足；综合评分达到阈值时系统会自动创建面试邀约。"
            + "这是写操作：调用前必须先向用户确认岗位与候选人范围。")
    public String runResumeMatch(
            @P("岗位 id（来自 listJobs 返回的 id）") Long jdId,
            @P("简历 id 列表，多个用英文逗号分隔；留空表示对当前用户全部已解析成功的简历批量匹配") String resumeIds) {
        List<Long> ids = parseResumeIds(resumeIds);
        String signature = ids.isEmpty() ? "ALL"
                : ids.stream().map(String::valueOf).collect(Collectors.joining(","));
        // 参数签名包含岗位 + 简历范围：不同岗位/不同候选人不能复用同一张确认卡片
        return executor.execute("runResumeMatch", "runResumeMatch:" + jdId + ":" + signature,
                MATCH_TIMEOUT_SECONDS, 1, () -> {
                    if (jdId == null || jdId < 1) {
                        throw new BusinessException("岗位 id 必须为正整数，可先调用 listJobs 获取");
                    }
                    MatchRunRequest request = new MatchRunRequest();
                    request.setJdId(jdId);
                    request.setResumeIds(ids.isEmpty() ? null : ids);
                    List<MatchResultVO> results = matchService.run(request);
                    List<Map<String, Object>> records = new ArrayList<>();
                    for (MatchResultVO item : results) {
                        Map<String, Object> row = new LinkedHashMap<>();
                        row.put("matchId", item.getId());
                        row.put("resumeId", item.getResumeId());
                        row.put("resumeName", item.getResumeName());
                        row.put("jdId", item.getJdId());
                        row.put("jdTitle", item.getJdTitle());
                        row.put("totalScore", item.getTotalScore());
                        row.put("educationScore", item.getEducationScore());
                        row.put("experienceScore", item.getExperienceScore());
                        row.put("skillScore", item.getSkillScore());
                        row.put("dutyScore", item.getDutyScore());
                        row.put("requirementScore", item.getRequirementScore());
                        row.put("matchedPoints", item.getMatchedPoints());
                        row.put("unmatchedPoints", item.getUnmatchedPoints());
                        row.put("summary", item.getSummary());
                        row.put("updateTime", text(item.getUpdateTime()));
                        records.add(row);
                    }
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("jdId", jdId);
                    data.put("count", records.size());
                    data.put("topScore", records.isEmpty() ? null : records.get(0).get("totalScore"));
                    data.put("records", records);
                    return data;
                });
    }

    /** 解析逗号分隔的简历 id；为空表示匹配全部已解析简历 */
    private List<Long> parseResumeIds(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>();
        for (String part : raw.split("[,，、\\s]+")) {
            String value = part.trim();
            if (value.isEmpty()) {
                continue;
            }
            try {
                long id = Long.parseLong(value);
                if (id < 1) {
                    throw new NumberFormatException(value);
                }
                ids.add(id);
            } catch (NumberFormatException e) {
                throw new BusinessException("简历 id 必须为正整数，多个用英文逗号分隔：" + value);
            }
        }
        return ids;
    }

    // ==================== 内部辅助 ====================

    private int normalizeLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    /** 可选 id：为空表示不过滤；传了但非正数视为参数错误 */
    private Long requirePositiveIdIfPresent(Long id, String fieldName) {
        if (id == null) {
            return null;
        }
        if (id < 1) {
            throw new BusinessException(fieldName + "必须为正整数，可先调用 listJobs 获取");
        }
        return id;
    }

    private String abbreviate(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        if (value.length() <= SUMMARY_PREVIEW_CHARS) {
            return value;
        }
        return value.substring(0, SUMMARY_PREVIEW_CHARS) + "…（总结过长已截断）";
    }

    private String text(LocalDateTime value) {
        return value == null ? null : value.toString();
    }
}
