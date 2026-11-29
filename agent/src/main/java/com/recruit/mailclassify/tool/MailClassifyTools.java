package com.recruit.mailclassify.tool;

import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.PageResult;
import com.recruit.mailclassify.dto.ClassifyStatsVO;
import com.recruit.mailclassify.dto.MailClassificationDetailVO;
import com.recruit.mailclassify.dto.MailClassificationVO;
import com.recruit.mailclassify.dto.MailboxBriefVO;
import com.recruit.mailclassify.dto.SyncedMailBriefVO;
import com.recruit.mailclassify.service.MailClassifyService;
import com.recruit.tool.support.AgentToolExecutor;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 供聊天 Agent 调用的「邮件分类」工具集（LangChain4j {@link Tool} 规范）。
 * <p>
 * 覆盖自动分类结果的全链路：查列表 → 看详情 → 人工审核 → 看统计。
 * 所有数据都由 {@link MailClassifyService} 按当前登录用户隔离，工具不接收 userId 参数，避免越权。
 * <p>
 * 返回值协议与其他工具一致：
 * <pre>
 * 成功：{ "success": true,  "data": { ... } }
 * 失败：{ "success": false, "message": "可读错误原因" }
 * </pre>
 * 超时、重试、异常兜底统一交给 {@link AgentToolExecutor}：
 * 查询类工具超时 10 秒、允许重试 1 次；审核是写操作，超时 15 秒且不重试（避免重复写标注数据）。
 * <p>
 * tool_code（方法名）与 agent_tool 表播种数据严格一致：
 * listUserMailboxes / listMailboxMails / classifyMail /
 * listMailClassifications / getMailClassificationDetail / reviewMailClassification / getMailClassifyStats。
 */
@Component
public class MailClassifyTools {

    /** 单次返回条数默认值 */
    private static final int DEFAULT_LIMIT = 10;
    /** 单次返回条数上限：避免把大量记录塞进模型上下文 */
    private static final int MAX_LIMIT = 50;
    /** 详情里邮件正文的最大展示长度：正文可能很长，超出部分截断并提示 */
    private static final int BODY_PREVIEW_CHARS = 2000;
    private static final int READ_TIMEOUT_SECONDS = 10;
    private static final int WRITE_TIMEOUT_SECONDS = 15;
    /** 立即分类：规则路径毫秒级，LLM 路径单次上限 15s，这里放宽到 30s；写操作不重试 */
    private static final int CLASSIFY_TIMEOUT_SECONDS = 30;
    /** 查询类工具允许重试 1 次（共 2 次尝试） */
    private static final int READ_ATTEMPTS = 2;
    /** 写操作不重试：超时后无法确认是否已写入，重试会产生重复标注 */
    private static final int WRITE_ATTEMPTS = 1;

    private final MailClassifyService service;
    private final AgentToolExecutor executor;

    public MailClassifyTools(MailClassifyService service, AgentToolExecutor executor) {
        this.service = service;
        this.executor = executor;
    }

    // ==================== Agent 工具方法 ====================

    // ==================== 邮箱与邮件概览 ====================

    /**
     * 查询当前用户绑定的全部邮箱。
     * <p>
     * 使用示例：「我有哪些邮箱？」「哪个是默认邮箱？」→ 无参数。
     * 需要按邮箱查邮件时，先调用本工具拿到 mailboxId。
     */
    @Tool(name = "listUserMailboxes", value = "查询当前用户绑定的全部邮箱（默认邮箱排最前）：邮箱 id、邮箱地址、是否默认、"
            + "是否已配置 IMAP、同步状态、最近同步时间、已同步邮件数。"
            + "需要查看某个邮箱里的邮件时，先调用本工具获取 mailboxId。")
    public String listUserMailboxes() {
        return executor.execute("listUserMailboxes", READ_TIMEOUT_SECONDS, READ_ATTEMPTS, () -> {
            List<MailboxBriefVO> boxes = service.mailboxes();
            List<Map<String, Object>> records = new ArrayList<>();
            for (MailboxBriefVO box : boxes) {
                records.add(mailboxBrief(box));
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("count", records.size());
            data.put("mailboxes", records);
            return data;
        });
    }

    /**
     * 查询指定邮箱已同步到本地的邮件列表。
     * <p>
     * 使用示例：
     * <ul>
     *   <li>「QQ 邮箱里有哪些邮件？」→ mailboxId 来自 listUserMailboxes</li>
     *   <li>「这个邮箱里有没有简历邮件？」→ keyword=简历</li>
     * </ul>
     */
    @Tool(name = "listMailboxMails", value = "查询指定邮箱已同步到本地的邮件列表（按接收时间倒序），返回 mailId、主题、发件人、"
            + "接收时间、附件名、是否已读、是否已分类及分类结论；支持按关键词过滤。"
            + "展示给用户时必须保留「邮件ID」列并原样填写 mailId，不能改写成 1、2、3 序号；"
            + "需要对这些邮件做简历分类时，先调用本工具获取 mailId。")
    public String listMailboxMails(
            @P("邮箱 id（来自 listUserMailboxes 返回的 mailboxId）") Long mailboxId,
            @P("关键词，匹配主题/摘要/发件人；留空表示不过滤") String keyword,
            @P("最多返回条数，默认 10，最大 50") Integer limit) {
        return executor.execute("listMailboxMails", READ_TIMEOUT_SECONDS, READ_ATTEMPTS, () -> {
            if (mailboxId == null || mailboxId < 1) {
                throw new BusinessException("邮箱 id 必须为正整数，可先调用 listUserMailboxes 获取");
            }
            PageResult<SyncedMailBriefVO> page = service.syncedMails(
                    mailboxId, keyword, 1, normalizeLimit(limit));
            List<Map<String, Object>> records = new ArrayList<>();
            for (SyncedMailBriefVO item : page.getRecords()) {
                records.add(syncedMail(item));
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("total", page.getTotal());
            data.put("count", records.size());
            data.put("records", records);
            return data;
        });
    }

    /**
     * 立即对指定邮件执行简历分类。
     * <p>
     * 使用示例：「第 3 封邮件是不是简历？帮我分类一下」→ mailId 来自 listMailboxMails。
     * 写操作：调用前先向用户确认邮件 id。
     */
    @Tool(name = "classifyMail", value = "对指定邮件立即执行简历分类（规则引擎优先，必要时调用当前用户激活的模型），"
            + "返回是否简历、分类状态、置信度、判定依据、命中规则与邮件正文摘要；已分类的邮件直接返回已有结果（幂等，不覆盖人工审核）。"
            + "这是写操作：调用前必须先向用户确认要分类的邮件 mailId。")
    public String classifyMail(
            @P("邮件 id（来自 listMailboxMails 返回的 mailId）") Long mailId) {
        return executor.execute("classifyMail", "classifyMail:" + mailId,
                CLASSIFY_TIMEOUT_SECONDS, WRITE_ATTEMPTS, () -> {
            if (mailId == null || mailId < 1) {
                throw new BusinessException("邮件 id 必须为正整数，可先调用 listMailboxMails 获取");
            }
            MailClassificationDetailVO detail = service.classifyAndDetail(mailId);
            Map<String, Object> data = brief(detail);
            data.put("mailboxEmail", detail.getMailboxEmail());
            data.put("receivedAt", text(detail.getReceivedAt()));
            data.put("reason", detail.getReason());
            data.put("matchedRules", detail.getMatchedRules());
            data.put("modelId", detail.getModelId());
            data.put("costMs", detail.getCostMs());
            data.put("body", abbreviateBody(detail.getBody()));
            return data;
        });
    }

    // ==================== 分类结果查询 / 审核 ====================

    /**
     * 查询分类结果列表。
     * <p>
     * 使用示例：
     * <ul>
     *   <li>「最近有哪些邮件被判为简历？」→ status=null, limit=10</li>
     *   <li>「还有多少邮件待我审核？列出来」→ status=PENDING_REVIEW</li>
     * </ul>
     */
    @Tool(name = "listMailClassifications", value = "查询当前登录用户的邮件自动分类（简历识别）结果，按时间倒序返回摘要；"
            + "可按状态过滤（待人工审核 / 自动通过 / 人工确认简历 / 人工确认非简历）。"
            + "需要拿到分类记录 id 时先调用本工具。")
    public String listMailClassifications(
            @P("分类状态过滤：PENDING_REVIEW=待人工审核，AUTO_APPROVED=自动通过，"
                    + "MANUAL_APPROVED=人工确认简历，MANUAL_REJECTED=人工确认非简历；留空表示全部") String status,
            @P("最多返回条数，默认 10，最大 50") Integer limit) {
        return executor.execute("listMailClassifications", READ_TIMEOUT_SECONDS, READ_ATTEMPTS, () -> {
            // 状态合法性由 Service 统一校验（非法值会返回可读业务错误）；这里先做大小写归一，容忍模型输出小写
            PageResult<MailClassificationVO> page = service.records(normalizeStatus(status), 1, normalizeLimit(limit));
            List<Map<String, Object>> records = new ArrayList<>();
            for (MailClassificationVO item : page.getRecords()) {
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
     * 查看单条分类记录的完整信息（含解密后的邮件正文与判定依据）。
     * <p>
     * 使用示例：「这封邮件为什么被判为简历？」→ classificationId 取自列表返回的 id。
     */
    @Tool(name = "getMailClassificationDetail", value = "查看单条邮件分类记录的完整信息：邮件主题/发件人/附件名、"
            + "分类结论、AI 判定依据、置信度、命中规则、模型与耗时，以及解密后的邮件正文（过长会截断）。"
            + "适合回答「这封邮件为什么被判为简历」这类追问。")
    public String getMailClassificationDetail(
            @P("分类记录 id（来自 listMailClassifications 返回的 id，不是邮件 id）") Long classificationId) {
        return executor.execute("getMailClassificationDetail", READ_TIMEOUT_SECONDS, READ_ATTEMPTS, () -> {
            Long id = requirePositiveId(classificationId, "分类记录 id");
            MailClassificationDetailVO detail = service.detail(id);
            Map<String, Object> data = brief(detail);
            data.put("mailboxEmail", detail.getMailboxEmail());
            data.put("toAddr", detail.getToAddr());
            data.put("receivedAt", text(detail.getReceivedAt()));
            data.put("sentAt", text(detail.getSentAt()));
            data.put("reason", detail.getReason());
            data.put("matchedRules", detail.getMatchedRules());
            data.put("modelId", detail.getModelId());
            data.put("costMs", detail.getCostMs());
            data.put("body", abbreviateBody(detail.getBody()));
            return data;
        });
    }

    /**
     * 人工审核一条待审核记录。
     * <p>
     * 使用示例：「第 12 条确认是简历，帮我审核通过」→ classificationId=12, isResume=true。
     * 写操作：调用前应先向用户确认对象与结论。
     */
    @Tool(name = "reviewMailClassification", value = "对一条待人工审核的邮件分类记录给出人工结论（简历 / 非简历），"
            + "审核结果会写回分类状态并回流为标注数据。只有 PENDING_REVIEW 状态的记录可审核。"
            + "这是写操作：调用前必须先向用户确认要审核的记录 id 与结论。")
    public String reviewMailClassification(
            @P("分类记录 id（来自 listMailClassifications 返回的 id）") Long classificationId,
            @P("审核结论：true=确认是简历，false=确认不是简历，不能为空") Boolean isResume) {
        // 参数签名区分"记录 id + 审核结论"：同一记录给不同结论时不应复用同一张确认卡片
        return executor.execute("reviewMailClassification",
                "reviewMailClassification:" + classificationId + ":" + isResume,
                WRITE_TIMEOUT_SECONDS, WRITE_ATTEMPTS, () -> {
            Long id = requirePositiveId(classificationId, "分类记录 id");
            if (isResume == null) {
                throw new BusinessException("请明确审核结论：true 表示简历，false 表示非简历");
            }
            MailClassificationDetailVO detail = service.review(id, isResume);
            Map<String, Object> data = brief(detail);
            data.put("syncedToResume", detail.getSyncedToResume());
            data.put("reviewTime", text(detail.getReviewTime()));
            return data;
        });
    }

    /**
     * 查询分类效果统计。
     * <p>
     * 使用示例：「分类准确率怎么样？」「现在有多少待审核？」
     */
    @Tool(name = "getMailClassifyStats", value = "查询邮件分类效果统计：分类总数、自动通过数、待人工审核数、已人工审核数、"
            + "简历/非简历数量、自动分类准确率（对比人工审核真值）与平均分类耗时。")
    public String getMailClassifyStats() {
        return executor.execute("getMailClassifyStats", READ_TIMEOUT_SECONDS, READ_ATTEMPTS, () -> {
            ClassifyStatsVO stats = service.stats();
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("total", stats.getTotal());
            data.put("autoApproved", stats.getAutoApproved());
            data.put("pendingReview", stats.getPendingReview());
            data.put("manualReviewed", stats.getManualReviewed());
            data.put("resumeCount", stats.getResumeCount());
            data.put("nonResumeCount", stats.getNonResumeCount());
            data.put("autoAccuracy", stats.getAutoAccuracy());
            data.put("accuracySample", stats.getAccuracySample());
            data.put("avgCostMs", stats.getAvgCostMs());
            return data;
        });
    }

    // ==================== 内部辅助 ====================

    /** 列表/详情共用的精简字段：只保留模型判断需要的信息，避免返回体过大 */
    private Map<String, Object> brief(MailClassificationVO vo) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", vo.getId());
        data.put("mailId", vo.getMailId());
        data.put("subject", vo.getSubject());
        data.put("fromName", vo.getFromName());
        data.put("fromAddr", vo.getFromAddr());
        data.put("attachmentNames", vo.getAttachmentNames());
        data.put("status", vo.getStatus());
        data.put("aiIsResume", vo.getAiIsResume());
        data.put("isResume", vo.getIsResume());
        data.put("confidence", vo.getConfidence());
        data.put("judgeSource", vo.getJudgeSource());
        data.put("resumeId", vo.getResumeId());
        data.put("importStatus", vo.getImportStatus());
        data.put("importError", vo.getImportError());
        data.put("createTime", text(vo.getCreateTime()));
        return data;
    }

    /** 邮箱概览的精简字段（不含任何 IMAP 凭据） */
    private Map<String, Object> mailboxBrief(MailboxBriefVO vo) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("mailboxId", vo.getMailboxId());
        data.put("email", vo.getEmail());
        data.put("isDefault", vo.getIsDefault());
        data.put("imapConfigured", vo.getImapConfigured());
        data.put("syncStatus", vo.getSyncStatus());
        data.put("lastSyncAt", text(vo.getLastSyncAt()));
        data.put("messageCount", vo.getMessageCount());
        return data;
    }

    /** 同步邮件摘要（不含正文，避免占用模型上下文） */
    private Map<String, Object> syncedMail(SyncedMailBriefVO vo) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("mailId", vo.getMailId());
        data.put("subject", vo.getSubject());
        data.put("fromName", vo.getFromName());
        data.put("fromAddr", vo.getFromAddr());
        data.put("receivedAt", text(vo.getReceivedAt()));
        data.put("attachmentNames", vo.getAttachmentNames());
        data.put("isRead", vo.getIsRead());
        data.put("classificationId", vo.getClassificationId());
        data.put("classifyStatus", vo.getClassifyStatus());
        data.put("isResume", vo.getIsResume());
        return data;
    }

    private Long requirePositiveId(Long id, String fieldName) {
        if (id == null || id < 1) {
            throw new BusinessException(fieldName + "必须为正整数，可先调用 listMailClassifications 获取");
        }
        return id;
    }

    private int normalizeLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    /** 状态归一：去空格并转大写；空值表示不过滤 */
    private String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        return status.trim().toUpperCase(Locale.ROOT);
    }

    /** 正文截断：保留可判断的前 N 个字符，并明确告知模型内容被截断 */
    private String abbreviateBody(String body) {
        if (body == null || body.isEmpty()) {
            return "";
        }
        if (body.length() <= BODY_PREVIEW_CHARS) {
            return body;
        }
        return body.substring(0, BODY_PREVIEW_CHARS) + "…（正文过长已截断，共 " + body.length() + " 字）";
    }

    private String text(LocalDateTime value) {
        return value == null ? null : value.toString();
    }
}
