package com.recruit.resume.tool;

import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.PageResult;
import com.recruit.resume.dto.ResumeUpdateRequest;
import com.recruit.resume.dto.ResumeVO;
import com.recruit.resume.service.ResumeService;
import com.recruit.task.dto.AsyncTaskType;
import com.recruit.task.dto.AsyncTaskVO;
import com.recruit.task.service.AsyncTaskService;
import com.recruit.tool.support.AgentToolExecutor;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 供聊天 Agent 调用的「简历解析」工具集（LangChain4j {@link Tool} 规范）。
 * <p>
 * 覆盖简历解析的完整闭环：查列表 → 看详情（结构化字段 + 原文）→ 重新解析 → 人工修正字段。
 * 所有数据都由 {@link ResumeService} 按当前登录用户隔离，工具不接收 userId 参数，避免越权。
 * <p>
 * 返回值协议与其他工具一致：
 * <pre>
 * 成功：{ "success": true,  "data": { ... } }
 * 失败：{ "success": false, "message": "可读错误原因" }
 * </pre>
 * 超时与重试：查询类工具超时 10 秒、可重试 1 次；重新解析可能触发图片识别模型，超时放宽到 120 秒；
 * 重新解析与人工修正都属于写操作，不重试（超时后无法确认是否已写入，重试会产生重复副作用）。
 * <p>
 * tool_code（方法名）与 agent_tool 表播种数据严格一致：
 * listResumes / getResumeDetail / reparseResume / updateResumeFields。
 */
@Component
public class ResumeTools {

    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 50;
    /** 详情里简历原文的最大展示长度：原文可能上千行，超出部分截断并提示 */
    private static final int RAW_TEXT_PREVIEW_CHARS = 3000;
    /** 工作年限的合理上限（年），用于拦截明显异常的人工输入 */
    private static final double MAX_WORK_YEARS = 80D;

    private static final int READ_TIMEOUT_SECONDS = 10;
    /** 写操作超时（重新解析已改为提交任务，这里只需覆盖提交动作） */
    private static final int WRITE_TIMEOUT_SECONDS = 15;
    private static final int READ_ATTEMPTS = 2;
    private static final int WRITE_ATTEMPTS = 1;

    private final ResumeService resumeService;
    /** 异步任务：重新解析改为"提交-查询状态"，避免长任务阻塞对话 */
    private final AsyncTaskService taskService;
    private final AgentToolExecutor executor;

    public ResumeTools(ResumeService resumeService, AsyncTaskService taskService, AgentToolExecutor executor) {
        this.resumeService = resumeService;
        this.taskService = taskService;
        this.executor = executor;
    }

    // ==================== Agent 工具方法 ====================

    /**
     * 查询简历列表。
     * <p>
     * 使用示例：
     * <ul>
     *   <li>「我上传了哪些简历？」→ keyword=null, parseStatus=null</li>
     *   <li>「哪些简历解析失败了？」→ parseStatus=FAILED</li>
     *   <li>「找一下张三的简历」→ keyword=张三</li>
     * </ul>
     */
    @Tool(name = "listResumes", value = "查询当前登录用户的简历列表（按上传时间倒序），支持按关键词（姓名/手机/邮箱/技能/文件名）"
            + "与解析状态过滤，返回简历 id、解析状态、关键字段摘要。需要简历 id 时先调用本工具。")
    public String listResumes(
            @P("关键词，匹配姓名/手机号/邮箱/技能/文件名；留空表示不过滤") String keyword,
            @P("解析状态过滤：PENDING=待解析，PARSING=解析中，SUCCESS=解析成功，FAILED=解析失败；留空表示全部") String parseStatus,
            @P("最多返回条数，默认 10，最大 50") Integer limit) {
        return executor.execute("listResumes", READ_TIMEOUT_SECONDS, READ_ATTEMPTS, () -> {
            // 状态与关键词的合法性由 Service 统一校验（非法状态会返回可读业务错误）；这里先做大小写归一
            PageResult<ResumeVO> page = resumeService.list(keyword, normalizeStatus(parseStatus), 1, normalizeLimit(limit));
            List<Map<String, Object>> records = new ArrayList<>();
            for (ResumeVO item : page.getRecords()) {
                records.add(brief(item));
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("total", page.getTotal());
            data.put("count", records.size());
            data.put("records", records);
            return data;
        });
    }

    /**
     * 查看单份简历详情（结构化字段 + 原文）。
     * <p>
     * 使用示例：「看看第 3 份简历的解析结果」→ resumeId 取自列表返回的 id。
     */
    @Tool(name = "getResumeDetail", value = "查看单份简历的完整解析结果：姓名/联系方式/工作年限/学历/院校/专业/技能/工作经历，"
            + "以及抽取出的简历原文（过长会截断）。用于核对解析是否准确或回答简历内容相关问题。")
    public String getResumeDetail(
            @P("简历 id（来自 listResumes 返回的 id）") Long resumeId) {
        return executor.execute("getResumeDetail", READ_TIMEOUT_SECONDS, READ_ATTEMPTS, () -> {
            Long id = requirePositiveId(resumeId);
            ResumeVO vo = resumeService.detail(id);
            Map<String, Object> data = brief(vo);
            data.put("workExperience", vo.getWorkExperience());
            data.put("parseError", vo.getParseError());
            data.put("rawText", abbreviate(vo.getRawText(), RAW_TEXT_PREVIEW_CHARS, "简历原文"));
            data.put("updateTime", text(vo.getUpdateTime()));
            return data;
        });
    }

    /**
     * 重新解析一份简历。
     * <p>
     * 使用示例：「第 5 份简历解析失败了，帮我重新解析」→ resumeId=5。
     * 写操作：调用前应先向用户确认对象。
     */
    @Tool(name = "reparseResume", value = "提交简历重新解析任务（异步）：重新抽取文件文本（PDF/Word 走文本抽取，图片走多模态模型识别）"
            + "并刷新结构化字段。立即返回 taskId 与状态，之后可用 getTaskStatus 查询进度与结果。"
            + "适用于解析失败或字段缺失后重试；文件丢失时任务会失败并提示重新上传。"
            + "这是写操作：调用前必须先向用户确认要重新解析的简历 id。")
    public String reparseResume(
            @P("简历 id（来自 listResumes 返回的 id）") Long resumeId) {
        return executor.execute("reparseResume", "reparseResume:" + resumeId,
                WRITE_TIMEOUT_SECONDS, WRITE_ATTEMPTS, () -> {
            Long id = requirePositiveId(resumeId);
            AsyncTaskVO task = taskService.submit(AsyncTaskType.RESUME_REPARSE, id, "简历重新解析",
                    () -> resumeService.reparse(id));
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", task.getId());
            data.put("status", task.getStatus());
            data.put("taskType", task.getTaskType());
            data.put("message", "已提交后台重新解析，请稍后用 getTaskStatus 查询任务进度与结果");
            return data;
        });
    }

    /**
     * 人工修正简历的结构化字段（只覆盖传入的非空字段）。
     * <p>
     * 使用示例：「第 3 份简历的手机号改成 13800000000」→ resumeId=3, phone="13800000000"，其余参数留空。
     * 写操作：调用前应先向用户确认修改内容。
     */
    @Tool(name = "updateResumeFields", value = "人工修正简历的结构化字段，只覆盖传入的非空字段（其余字段保持不变）；"
            + "解析失败的简历补齐信息后会自动转为解析成功，可继续参与岗位匹配。"
            + "这是写操作：调用前必须先向用户确认要修改的简历 id 与字段值。")
    public String updateResumeFields(
            @P("简历 id（来自 listResumes 返回的 id）") Long resumeId,
            @P("姓名；不修改请留空") String name,
            @P("手机号；不修改请留空") String phone,
            @P("邮箱；不修改请留空") String email,
            @P("工作年限（年），如 3 或 2.5，范围 0~80；不修改请留空") Double workYears,
            @P("学历，如 本科/硕士/大专；不修改请留空") String education,
            @P("毕业院校；不修改请留空") String school,
            @P("专业；不修改请留空") String major,
            @P("工作经历文本；不修改请留空") String workExperience,
            @P("技能，多个用英文逗号分隔；不修改请留空") String skills) {
        // 参数签名包含简历 id + 全部待改字段：不同字段修改不能复用同一张确认卡片
        String actionKey = "updateResumeFields:" + resumeId + ":"
                + Integer.toHexString(java.util.Objects.hash(name, phone, email, workYears,
                        education, school, major, workExperience, skills));
        return executor.execute("updateResumeFields", actionKey, WRITE_TIMEOUT_SECONDS, WRITE_ATTEMPTS, () -> {
            Long id = requirePositiveId(resumeId);
            if (workYears != null && (workYears < 0 || workYears > MAX_WORK_YEARS)) {
                throw new BusinessException("工作年限需在 0~" + (int) MAX_WORK_YEARS + " 年之间");
            }
            ResumeUpdateRequest request = new ResumeUpdateRequest();
            request.setName(name);
            request.setPhone(phone);
            request.setEmail(email);
            request.setWorkYears(workYears == null ? null : BigDecimal.valueOf(workYears));
            request.setEducation(education);
            request.setSchool(school);
            request.setMajor(major);
            request.setWorkExperience(workExperience);
            request.setSkills(skills);
            // 全部为空时由 Service 抛出"请至少修改一个字段"，这里不重复校验
            ResumeVO vo = resumeService.update(id, request);
            Map<String, Object> data = brief(vo);
            data.put("updateTime", text(vo.getUpdateTime()));
            return data;
        });
    }

    /**
     * 简历结构化分析（只读）。
     * <p>
     * 使用示例：
     * <ul>
     *   <li>「帮我分析一下第 3 份简历」→ resumeId=3</li>
     *   <li>「这份简历信息够不够用？能不能发面试邀约？」→ 依据返回的 missingFields / matchReady / inviteReady 回答</li>
     * </ul>
     */
    @Tool(name = "analyzeResume", value = "对单份简历做结构化分析：返回基础信息、字段完整度评分、缺失字段、技能清单、"
            + "工作年限与学历画像，并给出是否可以参与岗位匹配、是否可以发送面试邀约的建议。只读分析，不会修改简历数据。")
    public String analyzeResume(
            @P("简历 id（来自 listResumes 返回的 id）") Long resumeId) {
        return executor.execute("analyzeResume", READ_TIMEOUT_SECONDS, READ_ATTEMPTS, () -> {
            Long id = requirePositiveId(resumeId);
            ResumeVO vo = resumeService.detail(id);

            List<String> missing = new ArrayList<>();
            int filled = 0;
            filled += countFilled(vo.getName(), "姓名", missing);
            filled += countFilled(vo.getPhone(), "手机号", missing);
            filled += countFilled(vo.getEmail(), "邮箱", missing);
            filled += countFilled(vo.getWorkYears(), "工作年限", missing);
            filled += countFilled(vo.getEducation(), "学历", missing);
            filled += countFilled(vo.getSchool(), "毕业院校", missing);
            filled += countFilled(vo.getMajor(), "专业", missing);
            filled += countFilled(vo.getSkills(), "技能", missing);
            int completeness = Math.round(filled * 100F / 8);

            boolean parsed = "SUCCESS".equals(vo.getParseStatus());
            boolean hasEmail = vo.getEmail() != null && !vo.getEmail().isBlank();
            List<String> suggestions = new ArrayList<>();
            if (!parsed) {
                suggestions.add("简历尚未解析成功，建议先调用 reparseResume 重新解析，或人工补齐字段");
            }
            if (!hasEmail) {
                suggestions.add("未识别到候选人邮箱，无法发送面试邀约，建议人工补充");
            }
            if (vo.getWorkYears() == null) {
                suggestions.add("未识别到工作年限，岗位匹配的经验维度得分会偏低");
            }
            if (vo.getSkills() == null || vo.getSkills().isBlank()) {
                suggestions.add("未识别到技能信息，建议补充技能字段以提升匹配准确度");
            }
            if (suggestions.isEmpty()) {
                suggestions.add("字段完整，可直接参与岗位匹配与面试邀约");
            }

            Map<String, Object> data = brief(vo);
            data.put("completenessScore", completeness);
            data.put("missingFields", missing);
            data.put("skillList", splitSkills(vo.getSkills()));
            data.put("rawTextLength", vo.getRawText() == null ? 0 : vo.getRawText().length());
            data.put("workExperienceLength",
                    vo.getWorkExperience() == null ? 0 : vo.getWorkExperience().length());
            data.put("matchReady", parsed);
            data.put("inviteReady", parsed && hasEmail);
            data.put("suggestions", suggestions);
            return data;
        });
    }

    // ==================== 内部辅助 ====================

    /** 统计字段是否已填充；空值记入缺失清单 */
    private int countFilled(Object value, String label, List<String> missing) {
        boolean empty = value == null
                || (value instanceof CharSequence text && text.toString().isBlank());
        if (empty) {
            missing.add(label);
            return 0;
        }
        return 1;
    }

    /** 技能字段按常见分隔符拆成清单（去重、保持原顺序） */
    private List<String> splitSkills(String skills) {
        if (skills == null || skills.isBlank()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String part : skills.split("[,，、;；/|]+")) {
            String item = part.trim();
            if (!item.isEmpty() && !result.contains(item)) {
                result.add(item);
            }
        }
        return result;
    }

    /** 列表/详情共用的精简字段：只保留模型判断需要的信息，避免返回体过大（不含原文） */
    private Map<String, Object> brief(ResumeVO vo) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", vo.getId());
        data.put("fileName", vo.getFileName());
        data.put("fileType", vo.getFileType());
        data.put("parseStatus", vo.getParseStatus());
        data.put("name", vo.getName());
        data.put("phone", vo.getPhone());
        data.put("email", vo.getEmail());
        data.put("workYears", vo.getWorkYears());
        data.put("education", vo.getEducation());
        data.put("school", vo.getSchool());
        data.put("major", vo.getMajor());
        data.put("skills", vo.getSkills());
        data.put("createTime", text(vo.getCreateTime()));
        return data;
    }

    private Long requirePositiveId(Long id) {
        if (id == null || id < 1) {
            throw new BusinessException("简历 id 必须为正整数，可先调用 listResumes 获取");
        }
        return id;
    }

    private int normalizeLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    /** 解析状态归一：去空格并转大写；空值表示不过滤 */
    private String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        return status.trim().toUpperCase(Locale.ROOT);
    }

    private String abbreviate(String value, int max, String label) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        if (value.length() <= max) {
            return value;
        }
        return value.substring(0, max) + "…（" + label + "过长已截断，共 " + value.length() + " 字）";
    }

    private String text(LocalDateTime value) {
        return value == null ? null : value.toString();
    }
}
