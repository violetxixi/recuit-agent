package com.recruit.mailclassify.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.PageResult;
import com.recruit.llm.entity.LlmModelConfig;
import com.recruit.llm.service.AesEncryptor;
import com.recruit.llm.service.ChatModelFactory;
import com.recruit.llm.service.LlmModelService;
import com.recruit.mailbox.entity.UserMailbox;
import com.recruit.mailbox.mapper.UserMailboxMapper;
import com.recruit.mailclassify.config.MailClassifyProperties;
import com.recruit.mailclassify.dto.ClassifyStatsVO;
import com.recruit.mailclassify.dto.MailClassificationDetailVO;
import com.recruit.mailclassify.dto.MailClassificationVO;
import com.recruit.mailclassify.dto.MailboxBriefVO;
import com.recruit.mailclassify.dto.SyncedMailBriefVO;
import com.recruit.mailclassify.entity.MailClassification;
import com.recruit.mailclassify.entity.MailClassificationLabel;
import com.recruit.mailclassify.mapper.MailClassificationLabelMapper;
import com.recruit.mailclassify.mapper.MailClassificationMapper;
import com.recruit.mailsync.entity.MailMessage;
import com.recruit.mailsync.event.MailSyncedEvent;
import com.recruit.mailsync.mapper.MailMessageMapper;
import dev.langchain4j.model.chat.ChatModel;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 自动化邮件分类服务（简历识别）。
 * <p>
 * 触发方式：邮件同步完成后由 {@link MailSyncedEvent} 驱动，对本轮新增/更新的邮件异步分类，
 * 绝不阻塞同步主流程。分类链路：
 * <ol>
 *   <li><b>规则预筛</b>（{@link ResumeRuleEngine}）：毫秒级，高置信直接定论并自动通过；</li>
 *   <li><b>LLM 判定</b>：规则无法明确判定时，调用分类专用模型（未配置时回退当前用户激活模型），
 *       强制 JSON 输出（isResume / confidence / reason），单次调用受 llmTimeoutMs 限制；</li>
 *   <li><b>人工审核</b>：置信度低于阈值、模型超时、返回非法 JSON、无可用模型等情况，
 *       一律落 PENDING_REVIEW 进入人工队列，不做强制自动分类。</li>
 * </ol>
 * 每一次判定都会写入 mail_classification（结果 + 判定依据 + 置信度 + 状态 + 耗时），
 * 人工审核结果同时写入 mail_classification_label 作为标注数据回流。
 * <p>
 * 并发与性能：专用有界线程池（默认 4 线程 + 500 队列）处理邮件，规则路径毫秒级，
 * LLM 路径被 llmTimeoutMs 超时截断（默认 15s）；队列满时降级为直接转人工，保证单封耗时有界、结果可追溯。
 */
@Service
public class MailClassifyService {

    private static final Logger log = LoggerFactory.getLogger(MailClassifyService.class);

    public static final String STATUS_AUTO_APPROVED = "AUTO_APPROVED";
    public static final String STATUS_PENDING = "PENDING_REVIEW";
    public static final String STATUS_MANUAL_APPROVED = "MANUAL_APPROVED";
    public static final String STATUS_MANUAL_REJECTED = "MANUAL_REJECTED";

    private static final String SOURCE_RULE = "RULE";
    private static final String SOURCE_LLM = "LLM";
    private static final String SOURCE_NONE = "NONE";

    private static final String LABEL_SOURCE_AUTO = "AUTO";
    private static final String LABEL_SOURCE_MANUAL = "MANUAL";

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_REASON_LENGTH = 1000;

    private final MailClassificationMapper classificationMapper;
    private final MailClassificationLabelMapper labelMapper;
    private final MailMessageMapper messageMapper;
    private final UserMailboxMapper mailboxMapper;
    private final AesEncryptor encryptor;
    private final LlmModelService llmModelService;
    private final ChatModelFactory modelFactory;
    private final ResumeRuleEngine ruleEngine;
    private final MailClassifyProperties properties;
    private final MailResumeImportService mailResumeImportService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 分类专用线程池：与同步线程隔离，队列满时直接降级转人工，绝不阻塞调用方 */
    private final ExecutorService executor;

    public MailClassifyService(MailClassificationMapper classificationMapper,
                               MailClassificationLabelMapper labelMapper,
                               MailMessageMapper messageMapper,
                               UserMailboxMapper mailboxMapper,
                               AesEncryptor encryptor,
                               LlmModelService llmModelService,
                               ChatModelFactory modelFactory,
                               ResumeRuleEngine ruleEngine,
                               MailClassifyProperties properties,
                               MailResumeImportService mailResumeImportService) {
        this.classificationMapper = classificationMapper;
        this.labelMapper = labelMapper;
        this.messageMapper = messageMapper;
        this.mailboxMapper = mailboxMapper;
        this.encryptor = encryptor;
        this.llmModelService = llmModelService;
        this.modelFactory = modelFactory;
        this.ruleEngine = ruleEngine;
        this.properties = properties;
        this.mailResumeImportService = mailResumeImportService;

        int threads = Math.max(1, properties.getThreadPoolSize());
        int queueSize = Math.max(1, properties.getQueueCapacity());
        this.executor = new ThreadPoolExecutor(
                threads, threads, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queueSize),
                runnable -> {
                    Thread thread = new Thread(runnable, "mail-classify");
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    // ==================== 同步完成触发 ====================

    /**
     * 同步完成事件监听：清理全量重扫导致的过期分类，并把本轮邮件提交到分类线程池。
     * <p>
     * 该方法必须快速返回（只做提交，不等待分类结果），避免拖慢同步接口。
     */
    @EventListener
    public void onMailSynced(MailSyncedEvent event) {
        if (event == null || !properties.isEnabled()) {
            return;
        }
        if (event.isReset()) {
            // 全量重扫清空了本地邮件副本，旧分类/标注对应的 mail_id 已失效，一并清理
            try {
                cleanupMailbox(event.getUserId(), event.getMailboxId());
            } catch (Exception e) {
                log.warn("清理过期分类记录失败 userId={}, mailboxId={}, error={}",
                        event.getUserId(), event.getMailboxId(), e.getMessage());
            }
        }
        for (Long mailId : event.getMailIds()) {
            try {
                executor.execute(() -> classifyMail(event.getUserId(), mailId));
            } catch (RejectedExecutionException e) {
                // 队列已满：直接落待人工审核，保证每封邮件都有可追溯的分类记录
                log.warn("分类队列已满，邮件转人工审核 userId={}, mailId={}", event.getUserId(), mailId);
                try {
                    savePendingForBusyQueue(event.getUserId(), mailId);
                } catch (Exception ex) {
                    log.warn("队列繁忙降级写入失败 mailId={}, error={}", mailId, ex.getMessage());
                }
            }
        }
    }

    // ==================== 分类核心 ====================

    /**
     * 对单封邮件执行分类并落库（幂等：已有分类记录则直接跳过）。
     * <p>
     * 公开方法便于单元测试与后续手动补分类；正常入口是 {@link #onMailSynced(MailSyncedEvent)}。
     */
    public void classifyMail(Long userId, Long mailId) {
        if (userId == null || mailId == null) {
            return;
        }
        MailMessage mail = messageMapper.selectById(mailId);
        if (mail == null || !userId.equals(mail.getUserId())) {
            return;
        }
        if (findByMailId(mailId) != null) {
            // 已分类（含人工审核结果），不覆盖
            return;
        }

        long start = System.currentTimeMillis();
        try {
            String body = decryptBody(mail.getBodyCipher());
            ResumeRuleEngine.RuleResult rule = ruleEngine.evaluate(
                    mail.getSubject(), mail.getFromName(), mail.getFromAddr(),
                    mail.getAttachmentNames(), body,
                    properties.getRuleHighConfidence(), properties.getRuleLowConfidence());

            Outcome outcome = rule.decisive()
                    ? fromRule(rule)
                    : fromLlm(userId, mail, body, rule);

            save(mail, outcome, rule.matchedRules(), System.currentTimeMillis() - start);
        } catch (Exception e) {
            log.warn("邮件分类异常，转人工审核 mailId={}, error={}", mailId, e.getMessage());
            // 兜底：任何异常都不让邮件"消失"，统一落待人工审核
            try {
                save(mail, new Outcome(null, null, 0D, SOURCE_NONE,
                        "分类过程异常：" + e.getMessage(), null),
                        Collections.emptyList(), System.currentTimeMillis() - start);
            } catch (DuplicateKeyException ignore) {
                // 并发下已被另一线程写入，忽略
            } catch (Exception ex) {
                log.warn("分类兜底落库失败 mailId={}, error={}", mailId, ex.getMessage());
            }
        }
    }

    /** 规则可直接定论：高置信自动通过 */
    private Outcome fromRule(ResumeRuleEngine.RuleResult rule) {
        int label = Boolean.TRUE.equals(rule.verdict()) ? 1 : 0;
        return new Outcome(label, label, rule.confidence(), SOURCE_RULE,
                "规则命中：" + joinRules(rule.matchedRules()), null);
    }

    /**
     * 解析邮件分类使用的模型。
     * <p>
     * 优先使用 {@code mail.classify.model-id} 指定的模型（如 qwen3-vl:4b），
     * 未配置、已停用、不存在或对当前用户不可见时，回退到当前用户激活模型。
     */
    private LlmModelConfig resolveClassifyModel(Long userId) {
        String preferred = properties.getModelId();
        if (preferred != null && !preferred.isBlank()) {
            try {
                LlmModelConfig model = llmModelService.resolveVisibleModelForUser(userId, preferred);
                if (model != null) {
                    return model;
                }
                log.warn("邮件分类专用模型不可用，回退激活模型 userId={}, modelId={}", userId, preferred);
            } catch (Exception e) {
                log.warn("解析邮件分类专用模型失败，回退激活模型 userId={}, modelId={}, error={}",
                        userId, preferred, e.getMessage());
            }
        }
        return llmModelService.resolveActiveModelForUser(userId);
    }

    /**
     * 规则无法定论 → 调用分类专用模型（未配置时回退当前用户激活模型）判定。
     * 任何失败（无模型 / 超时 / 非法 JSON）都降级为待人工审核，并保留原因。
     */
    private Outcome fromLlm(Long userId, MailMessage mail, String body, ResumeRuleEngine.RuleResult rule) {
        LlmModelConfig model;
        try {
            model = resolveClassifyModel(userId);
        } catch (Exception e) {
            return new Outcome(null, null, rule.confidence(), SOURCE_NONE,
                    "无可用模型，转人工审核；规则命中：" + joinRules(rule.matchedRules()), null);
        }

        String raw;
        try {
            // 用固定超时实例：单封 LLM 判定最多等待 llmTimeoutMs（默认 15s），超时即转人工
            ChatModel chatModel = modelFactory.build(model, Duration.ofMillis(properties.getLlmTimeoutMs()));
            raw = chatModel.chat(buildPrompt(mail, body, rule));
        } catch (Exception e) {
            return new Outcome(null, null, rule.confidence(), SOURCE_LLM,
                    "模型判定超时或失败（" + e.getClass().getSimpleName() + "），转人工审核；规则命中："
                            + joinRules(rule.matchedRules()), model.getModelId());
        }

        LlmVerdict verdict;
        try {
            verdict = parseVerdict(raw);
        } catch (Exception e) {
            return new Outcome(null, null, 0D, SOURCE_LLM,
                    "模型返回不是合法 JSON，转人工审核：" + abbreviate(raw, 200), model.getModelId());
        }

        int aiLabel = verdict.isResume() ? 1 : 0;
        double threshold = properties.getConfidenceThreshold();
        if (verdict.confidence() >= threshold) {
            return new Outcome(aiLabel, aiLabel, verdict.confidence(), SOURCE_LLM,
                    "模型判定：" + verdict.reason(), model.getModelId());
        }
        return new Outcome(aiLabel, null, verdict.confidence(), SOURCE_LLM,
                "模型置信度 " + verdict.confidence() + " 低于阈值 " + threshold
                        + "，转人工审核；模型理由：" + verdict.reason(), model.getModelId());
    }

    /** 写入分类结果 + 自动标注回流（AI 有初步结论时） */
    private void save(MailMessage mail, Outcome outcome, List<String> matchedRules, long costMs) {
        LocalDateTime now = LocalDateTime.now();
        MailClassification entity = new MailClassification();
        entity.setMailId(mail.getId());
        entity.setMailboxId(mail.getMailboxId());
        entity.setUserId(mail.getUserId());
        entity.setSubject(cut(mail.getSubject(), 512));
        entity.setFromName(cut(mail.getFromName(), 128));
        entity.setFromAddr(cut(mail.getFromAddr(), 255));
        entity.setAttachmentNames(cut(mail.getAttachmentNames(), 1024));
        entity.setAiIsResume(outcome.aiIsResume());
        entity.setIsResume(outcome.finalIsResume());
        entity.setConfidence(round(outcome.confidence()));
        entity.setJudgeSource(outcome.source());
        entity.setReason(cut(outcome.reason(), MAX_REASON_LENGTH));
        entity.setMatchedRules(cut(toJson(matchedRules), 2000));
        entity.setStatus(outcome.finalIsResume() == null ? STATUS_PENDING : STATUS_AUTO_APPROVED);
        entity.setModelId(outcome.modelId());
        entity.setCostMs((int) Math.min(costMs, Integer.MAX_VALUE));
        entity.setSyncedToResume(0);
        entity.setCreateTime(now);
        entity.setUpdateTime(now);
        classificationMapper.insert(entity);

        // 自动标注回流：只有 AI 给出了初步结论才记录，供后续与人工标注对比
        if (outcome.aiIsResume() != null) {
            insertLabel(entity, outcome.aiIsResume(), LABEL_SOURCE_AUTO,
                    outcome.confidence(), null, now);
        }

        // 自动通过且判定为简历 → 异步导入简历库（失败不影响分类结果）
        if (Integer.valueOf(1).equals(outcome.finalIsResume()) && STATUS_AUTO_APPROVED.equals(entity.getStatus())) {
            mailResumeImportService.triggerAsync(mail.getUserId(), mail.getId());
        }
    }

    /** 队列繁忙降级：直接写待人工审核记录 */
    private void savePendingForBusyQueue(Long userId, Long mailId) {
        MailMessage mail = messageMapper.selectById(mailId);
        if (mail == null || !userId.equals(mail.getUserId()) || findByMailId(mailId) != null) {
            return;
        }
        save(mail, new Outcome(null, null, 0D, SOURCE_NONE,
                "分类队列繁忙，转人工审核", null), Collections.emptyList(), 0L);
    }

    private void cleanupMailbox(Long userId, Long mailboxId) {
        labelMapper.delete(new QueryWrapper<MailClassificationLabel>()
                .eq("user_id", userId)
                .eq("mailbox_id", mailboxId));
        classificationMapper.delete(new QueryWrapper<MailClassification>()
                .eq("user_id", userId)
                .eq("mailbox_id", mailboxId));
    }

    // ==================== 查询 / 审核 / 统计 ====================

    /** 分页查询分类记录（status 可选：PENDING_REVIEW / AUTO_APPROVED / MANUAL_APPROVED / MANUAL_REJECTED） */
    public PageResult<MailClassificationVO> records(String status, int page, int size) {
        Long me = currentUserId();
        int pageNo = Math.max(page, 1);
        int pageSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);

        QueryWrapper<MailClassification> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", me);
        if (status != null && !status.isBlank()) {
            validateStatus(status);
            wrapper.eq("status", status);
        }
        wrapper.orderByDesc("create_time").orderByDesc("id");

        Page<MailClassification> result = classificationMapper.selectPage(new Page<>(pageNo, pageSize), wrapper);
        Map<Long, MailMessage> mailMap = loadMails(result.getRecords());
        List<MailClassificationVO> records = result.getRecords().stream()
                .map(item -> toVO(item, mailMap.get(item.getMailId())))
                .collect(Collectors.toList());
        return new PageResult<>(pageNo, pageSize, result.getTotal(), records);
    }

    /** 分类详情：附带解密后的邮件正文，供审核人员判断 */
    public MailClassificationDetailVO detail(Long id) {
        Long me = currentUserId();
        MailClassification entity = requireOwned(me, id);

        MailClassificationDetailVO vo = new MailClassificationDetailVO();
        copyToVO(entity, null, vo);

        MailMessage mail = messageMapper.selectById(entity.getMailId());
        if (mail != null) {
            vo.setSnippet(mail.getSnippet());
            vo.setReceivedAt(mail.getReceivedAt());
            vo.setToAddr(mail.getToAddr());
            vo.setSentAt(mail.getSentAt());
            vo.setBody(decryptBody(mail.getBodyCipher()));
        } else {
            vo.setBody("");
        }
        UserMailbox box = mailboxMapper.selectById(entity.getMailboxId());
        vo.setMailboxEmail(box == null ? null : box.getEmail());
        return vo;
    }

    /**
     * 人工审核：确认该邮件是否为简历。
     * <p>
     * 仅待审核记录可被审核；审核结果写入分类表（MANUAL_APPROVED / MANUAL_REJECTED），
     * 同时写入 mail_classification_label 作为人工标注回流数据，并标记已同步简历系统。
     */
    public MailClassificationDetailVO review(Long id, Boolean isResume) {
        Long me = currentUserId();
        if (isResume == null) {
            throw new BusinessException(400, "请选择审核结果（是简历 / 非简历）");
        }
        MailClassification entity = requireOwned(me, id);
        if (!STATUS_PENDING.equals(entity.getStatus())) {
            throw new BusinessException("该邮件已处理，无需重复审核");
        }

        LocalDateTime now = LocalDateTime.now();
        int label = isResume ? 1 : 0;
        entity.setIsResume(label);
        entity.setStatus(label == 1 ? STATUS_MANUAL_APPROVED : STATUS_MANUAL_REJECTED);
        // syncedToResume 由导入服务在真正生成简历后回写，避免"审核通过但无简历"的假同步
        entity.setReviewBy(me);
        entity.setReviewTime(now);
        entity.setUpdateTime(now);
        classificationMapper.updateById(entity);

        // 人工标注回流（同一邮件可能已有 AUTO 标注，这里追加 MANUAL，作为真值）
        insertLabel(entity, label, LABEL_SOURCE_MANUAL, 1.0D, me, now);
        // 确认为简历 → 异步导入简历库
        if (label == 1) {
            mailResumeImportService.triggerAsync(me, entity.getMailId());
        }
        log.info("邮件分类人工审核完成 classificationId={}, mailId={}, isResume={}, reviewer={}",
                id, entity.getMailId(), label, me);
        return detail(id);
    }

    /**
     * 回溯补偿：为本用户尚未分类的历史邮件补分类，并重试"已判定为简历但未成功导入"的记录。
     * <p>
     * 只提交异步任务并立即返回统计，适合修复"分类功能上线前已同步"的存量邮件；
     * 不走全量同步，避免清空本地副本。单次提交量受分类线程池队列限制，队列满的邮件落待人工审核。
     */
    public Map<String, Object> backfill() {
        if (!properties.isEnabled()) {
            throw new BusinessException("邮件自动分类已关闭，请先在配置中开启 mail.classify.enabled");
        }
        Long me = currentUserId();
        List<MailMessage> mails = messageMapper.selectList(new QueryWrapper<MailMessage>().eq("user_id", me));
        List<MailClassification> existing = classificationMapper.selectList(
                new QueryWrapper<MailClassification>().eq("user_id", me));
        Set<Long> classifiedMailIds = new HashSet<>();
        for (MailClassification entity : existing) {
            classifiedMailIds.add(entity.getMailId());
        }

        int submitted = 0;
        int rejected = 0;
        for (MailMessage mail : mails) {
            if (classifiedMailIds.contains(mail.getId())) {
                continue;
            }
            try {
                executor.execute(() -> classifyMail(me, mail.getId()));
                submitted++;
            } catch (RejectedExecutionException e) {
                savePendingForBusyQueue(me, mail.getId());
                rejected++;
            }
        }

        int importRetried = 0;
        for (MailClassification entity : existing) {
            boolean approved = STATUS_AUTO_APPROVED.equals(entity.getStatus())
                    || STATUS_MANUAL_APPROVED.equals(entity.getStatus());
            boolean imported = MailResumeImportService.STATUS_IMPORTED.equals(entity.getImportStatus());
            if (Integer.valueOf(1).equals(entity.getIsResume()) && approved && !imported) {
                mailResumeImportService.triggerAsync(me, entity.getMailId());
                importRetried++;
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalMails", mails.size());
        result.put("newlyClassified", submitted);
        result.put("rejected", rejected);
        result.put("importRetried", importRetried);
        log.info("邮件分类回溯完成 userId={}, total={}, submitted={}, rejected={}, importRetried={}",
                me, mails.size(), submitted, rejected, importRetried);
        return result;
    }

    /** 分类效果统计：自动/待审核/已审核数量 + 自动分类准确率（对比人工真值） */
    public ClassifyStatsVO stats() {
        Long me = currentUserId();
        ClassifyStatsVO vo = new ClassifyStatsVO();
        vo.setTotal(countBy(me, null));
        vo.setAutoApproved(countBy(me, STATUS_AUTO_APPROVED));
        vo.setPendingReview(countBy(me, STATUS_PENDING));
        vo.setManualReviewed(countBy(me, STATUS_MANUAL_APPROVED) + countBy(me, STATUS_MANUAL_REJECTED));

        QueryWrapper<MailClassification> resumeWrapper = new QueryWrapper<>();
        resumeWrapper.eq("user_id", me).eq("is_resume", 1);
        long resumeCount = nullToZero(classificationMapper.selectCount(resumeWrapper));
        vo.setResumeCount(resumeCount);
        vo.setNonResumeCount(countBy(me, null) - resumeCount);

        // 准确率样本：已人工审核且 AI 曾给出初步结论的记录
        QueryWrapper<MailClassification> accuracyWrapper = new QueryWrapper<>();
        accuracyWrapper.eq("user_id", me)
                .in("status", List.of(STATUS_MANUAL_APPROVED, STATUS_MANUAL_REJECTED))
                .isNotNull("ai_is_resume");
        List<MailClassification> reviewed = classificationMapper.selectList(accuracyWrapper);
        if (!reviewed.isEmpty()) {
            long matched = reviewed.stream()
                    .filter(item -> item.getAiIsResume() != null && item.getAiIsResume().equals(item.getIsResume()))
                    .count();
            vo.setAccuracySample(reviewed.size());
            vo.setAutoAccuracy(round((double) matched / reviewed.size()));
        }

        vo.setAvgCostMs(avgCostMs(me));
        return vo;
    }

    // ==================== 邮箱 / 同步邮件概览（聊天 Agent 工具使用） ====================

    /**
     * 当前用户绑定的全部邮箱概览（默认邮箱排最前）。
     * <p>
     * 供聊天 Agent 回答"我有哪些邮箱"：返回邮箱 id、地址、是否默认、是否配置 IMAP、
     * 同步状态与已同步邮件数。不返回 IMAP 账号/密码等敏感信息。
     * 邮件数量按 user_id + mailbox_id 精确统计（单个用户最多 5 个邮箱，逐条 count 成本可接受）。
     */
    public List<MailboxBriefVO> mailboxes() {
        Long me = currentUserId();
        List<UserMailbox> boxes = mailboxMapper.selectList(new QueryWrapper<UserMailbox>()
                .eq("user_id", me)
                .orderByDesc("is_default")
                .orderByAsc("id"));
        List<MailboxBriefVO> result = new ArrayList<>();
        for (UserMailbox box : boxes) {
            MailboxBriefVO vo = new MailboxBriefVO();
            vo.setMailboxId(box.getId());
            vo.setEmail(box.getEmail());
            vo.setIsDefault(box.getIsDefault());
            vo.setImapConfigured(isImapConfigured(box));
            vo.setSyncStatus(box.getSyncStatus() == null ? "IDLE" : box.getSyncStatus());
            vo.setLastSyncAt(box.getLastSyncAt());
            vo.setMessageCount(nullToZero(messageMapper.selectCount(new QueryWrapper<MailMessage>()
                    .eq("user_id", me)
                    .eq("mailbox_id", box.getId()))));
            result.add(vo);
        }
        return result;
    }

    /**
     * 查询指定邮箱已同步到本地的邮件（按接收时间倒序，支持关键词与分页）。
     * <p>
     * 供聊天 Agent 回答"这个邮箱有哪些邮件"：返回的 {@code mailId} 可直接传给
     * {@link #classifyAndDetail(Long)} 做分类。列表同时回填已有分类状态，避免重复分类。
     *
     * @param mailboxId 绑定邮箱 id（必须是当前用户的邮箱，否则 403）
     * @param keyword   关键词，匹配主题/摘要/发件人；为空表示不过滤
     */
    public PageResult<SyncedMailBriefVO> syncedMails(Long mailboxId, String keyword, int page, int size) {
        Long me = currentUserId();
        UserMailbox box = requireOwnedMailbox(me, mailboxId);
        int pageNo = Math.max(page, 1);
        int pageSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);

        QueryWrapper<MailMessage> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", me).eq("mailbox_id", mailboxId);
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like("subject", kw)
                    .or().like("snippet", kw)
                    .or().like("from_addr", kw)
                    .or().like("from_name", kw));
        }
        wrapper.orderByDesc("received_at").orderByDesc("id");

        Page<MailMessage> result = messageMapper.selectPage(new Page<>(pageNo, pageSize), wrapper);
        Map<Long, MailClassification> classifications = loadClassifications(me, result.getRecords());
        List<SyncedMailBriefVO> records = new ArrayList<>();
        for (MailMessage mail : result.getRecords()) {
            records.add(toSyncedMailVO(mail, box.getEmail(), classifications.get(mail.getId())));
        }
        return new PageResult<>(pageNo, pageSize, result.getTotal(), records);
    }

    /**
     * 立即对指定同步邮件执行简历分类，并返回分类详情（供聊天 Agent 调用）。
     * <p>
     * 幂等：{@link #classifyMail(Long, Long)} 发现已有分类记录会直接跳过，
     * 因此重复调用不会覆盖人工审核结果；分类完成后统一按分类记录 id 返回详情。
     *
     * @param mailId 本地邮件 id（mail_message.id）
     * @return 分类详情（含判定依据、置信度、正文摘要）
     */
    public MailClassificationDetailVO classifyAndDetail(Long mailId) {
        Long me = currentUserId();
        if (mailId == null || mailId < 1) {
            throw new BusinessException("邮件 id 必须为正整数，可先调用 listMailboxMails 获取");
        }
        MailMessage mail = messageMapper.selectById(mailId);
        if (mail == null || !me.equals(mail.getUserId())) {
            throw new BusinessException(403, "无权访问该邮件");
        }
        classifyMail(me, mailId);
        MailClassification entity = findByMailId(mailId);
        if (entity == null) {
            throw new BusinessException("邮件分类未完成，请稍后重试，或到「邮件分类」页面查看");
        }
        return detail(entity.getId());
    }

    // ==================== 私有辅助 ====================

    private MailClassification findByMailId(Long mailId) {
        QueryWrapper<MailClassification> wrapper = new QueryWrapper<>();
        wrapper.eq("mail_id", mailId).last("limit 1");
        return classificationMapper.selectOne(wrapper);
    }

    /** 批量加载某一页邮件的分类结果，key = mailId */
    private Map<Long, MailClassification> loadClassifications(Long userId, List<MailMessage> mails) {
        if (mails == null || mails.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> mailIds = mails.stream().map(MailMessage::getId).collect(Collectors.toList());
        QueryWrapper<MailClassification> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId).in("mail_id", mailIds);
        List<MailClassification> list = classificationMapper.selectList(wrapper);
        Map<Long, MailClassification> map = new HashMap<>();
        for (MailClassification entity : list) {
            map.put(entity.getMailId(), entity);
        }
        return map;
    }

    /** 邮件摘要 → 工具返回值（不含正文，控制模型上下文大小） */
    private SyncedMailBriefVO toSyncedMailVO(MailMessage mail, String mailboxEmail,
                                              MailClassification classification) {
        SyncedMailBriefVO vo = new SyncedMailBriefVO();
        vo.setMailId(mail.getId());
        vo.setMailboxId(mail.getMailboxId());
        vo.setMailboxEmail(mailboxEmail);
        vo.setSubject(mail.getSubject());
        vo.setFromName(mail.getFromName());
        vo.setFromAddr(mail.getFromAddr());
        vo.setReceivedAt(mail.getReceivedAt());
        vo.setAttachmentNames(mail.getAttachmentNames());
        vo.setIsRead(mail.getIsRead());
        if (classification != null) {
            vo.setClassificationId(classification.getId());
            vo.setClassifyStatus(classification.getStatus());
            vo.setIsResume(classification.getIsResume());
        }
        return vo;
    }

    /** 邮箱归属校验：不存在或非本人一律 403，避免通过 mailboxId 越权 */
    private UserMailbox requireOwnedMailbox(Long userId, Long mailboxId) {
        UserMailbox box = mailboxId == null ? null : mailboxMapper.selectById(mailboxId);
        if (box == null || !userId.equals(box.getUserId())) {
            throw new BusinessException(403, "无权访问该邮箱");
        }
        return box;
    }

    /** 是否具备 IMAP 连接基础信息（地址 + 密码密文） */
    private boolean isImapConfigured(UserMailbox box) {
        return box != null
                && box.getImapHost() != null && !box.getImapHost().isBlank()
                && box.getImapPasswordCipher() != null && !box.getImapPasswordCipher().isBlank();
    }

    private void insertLabel(MailClassification classification, int label, String source,
                             Double confidence, Long operatorId, LocalDateTime now) {
        MailClassificationLabel entity = new MailClassificationLabel();
        entity.setMailId(classification.getMailId());
        entity.setClassificationId(classification.getId());
        entity.setMailboxId(classification.getMailboxId());
        entity.setUserId(classification.getUserId());
        entity.setLabel(label);
        entity.setLabelSource(source);
        entity.setConfidence(round(confidence));
        entity.setOperatorId(operatorId);
        entity.setCreateTime(now);
        labelMapper.insert(entity);
    }

    private MailClassification requireOwned(Long userId, Long id) {
        MailClassification entity = id == null ? null : classificationMapper.selectById(id);
        if (entity == null || !userId.equals(entity.getUserId())) {
            throw new BusinessException(403, "无权访问该分类记录");
        }
        return entity;
    }

    private MailClassificationVO toVO(MailClassification entity, MailMessage mail) {
        MailClassificationVO vo = new MailClassificationVO();
        copyToVO(entity, mail, vo);
        return vo;
    }

    private void copyToVO(MailClassification entity, MailMessage mail, MailClassificationVO vo) {
        vo.setId(entity.getId());
        vo.setMailId(entity.getMailId());
        vo.setMailboxId(entity.getMailboxId());
        vo.setSubject(entity.getSubject());
        vo.setFromName(entity.getFromName());
        vo.setFromAddr(entity.getFromAddr());
        vo.setAttachmentNames(entity.getAttachmentNames());
        vo.setAiIsResume(entity.getAiIsResume());
        vo.setIsResume(entity.getIsResume());
        vo.setConfidence(entity.getConfidence());
        vo.setJudgeSource(entity.getJudgeSource());
        vo.setReason(entity.getReason());
        vo.setMatchedRules(entity.getMatchedRules());
        vo.setStatus(entity.getStatus());
        vo.setModelId(entity.getModelId());
        vo.setCostMs(entity.getCostMs());
        vo.setSyncedToResume(entity.getSyncedToResume());
        vo.setResumeId(entity.getResumeId());
        vo.setImportStatus(entity.getImportStatus() == null ? "NOT_IMPORTED" : entity.getImportStatus());
        vo.setImportError(entity.getImportError());
        vo.setImportTime(entity.getImportTime());
        vo.setReviewTime(entity.getReviewTime());
        vo.setCreateTime(entity.getCreateTime());
        if (mail != null) {
            vo.setSnippet(mail.getSnippet());
            vo.setReceivedAt(mail.getReceivedAt());
        }
    }

    private Map<Long, MailMessage> loadMails(List<MailClassification> list) {
        if (list == null || list.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> ids = list.stream().map(MailClassification::getMailId).distinct().collect(Collectors.toList());
        List<MailMessage> mails = messageMapper.selectBatchIds(ids);
        Map<Long, MailMessage> map = new HashMap<>();
        if (mails != null) {
            for (MailMessage mail : mails) {
                map.put(mail.getId(), mail);
            }
        }
        return map;
    }

    private long countBy(Long userId, String status) {
        QueryWrapper<MailClassification> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId);
        if (status != null) {
            wrapper.eq("status", status);
        }
        return nullToZero(classificationMapper.selectCount(wrapper));
    }

    /**
     * 平均分类耗时（毫秒）。
     * <p>
     * 这里有两个必须处理的边界，否则统计接口会直接 500：
     * <ol>
     *   <li>用户还没有任何分类记录时，MySQL 的 {@code AVG(cost_ms)} 返回 NULL，用 IFNULL 兜底为 0；</li>
     *   <li>MyBatis 默认 {@code returnInstanceForEmptyRow=false}，聚合查询返回的"整行全 NULL"结果会被映射成
     *       {@code null} 元素（List 长度为 1 但元素为 null），因此不能直接 {@code maps.get(0).get(...)}。</li>
     * </ol>
     */
    private Double avgCostMs(Long userId) {
        QueryWrapper<MailClassification> wrapper = new QueryWrapper<>();
        wrapper.select("IFNULL(AVG(cost_ms), 0) AS avg_cost").eq("user_id", userId);
        List<Map<String, Object>> maps = classificationMapper.selectMaps(wrapper);
        if (maps == null || maps.isEmpty()) {
            return 0D;
        }
        for (Map<String, Object> row : maps) {
            if (row == null) {
                // 整行全 NULL 被 MyBatis 映射为 null 元素，跳过
                continue;
            }
            Object value = row.get("avg_cost");
            // 值为 NULL 或类型异常时按 0 处理，统计数据缺失不应让整个接口失败
            return value instanceof Number number ? round(number.doubleValue()) : 0D;
        }
        return 0D;
    }

    private void validateStatus(String status) {
        if (!List.of(STATUS_AUTO_APPROVED, STATUS_PENDING,
                STATUS_MANUAL_APPROVED, STATUS_MANUAL_REJECTED).contains(status)) {
            throw new BusinessException(400, "非法的分类状态：" + status);
        }
    }

    /** 组装 LLM 判定提示词：要求严格 JSON 输出，便于程序解析 */
    private String buildPrompt(MailMessage mail, String body, ResumeRuleEngine.RuleResult rule) {
        String excerpt = body == null ? "" : body;
        if (excerpt.length() > properties.getMaxBodyChars()) {
            excerpt = excerpt.substring(0, properties.getMaxBodyChars()) + "\n...（正文过长已截断）";
        }
        return """
                你是企业招聘邮件分类助手。请判断下面这封邮件是否属于「简历类邮件」。
                简历类邮件指：求职者投递的个人简历/履历，或招聘平台转发/推荐的候选人简历。
                面试邀约、广告营销、系统通知、账单等都不属于简历类邮件。

                只输出一个 JSON 对象，不要输出任何解释或 Markdown 代码块：
                {"isResume": true 或 false, "confidence": 0 到 1 之间的小数, "reason": "不超过80字的判定依据"}

                【邮件主题】%s
                【发件人】%s <%s>
                【附件】%s
                【规则预筛】简历倾向分数 %.2f；命中：%s
                【正文】
                %s
                """.formatted(
                nullToEmpty(mail.getSubject()),
                nullToEmpty(mail.getFromName()),
                nullToEmpty(mail.getFromAddr()),
                nullToEmpty(mail.getAttachmentNames()).isBlank() ? "无附件" : mail.getAttachmentNames(),
                rule.score(),
                rule.matchedRules().isEmpty() ? "无" : String.join("；", rule.matchedRules()),
                excerpt);
    }

    /**
     * 解析模型返回：容忍前后多余文本与 Markdown 代码块，只截取第一个 JSON 对象。
     * 任一字段缺失或类型非法都抛异常，由调用方转为待人工审核。
     */
    private LlmVerdict parseVerdict(String raw) throws Exception {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("模型返回为空");
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalArgumentException("模型返回不包含 JSON 对象");
        }
        JsonNode node = objectMapper.readTree(raw.substring(start, end + 1));
        JsonNode isResumeNode = node.get("isResume");
        if (isResumeNode == null || !isResumeNode.isBoolean()) {
            throw new IllegalArgumentException("缺少布尔字段 isResume");
        }
        JsonNode confidenceNode = node.get("confidence");
        if (confidenceNode == null || !confidenceNode.isNumber()) {
            throw new IllegalArgumentException("缺少数值字段 confidence");
        }
        double confidence = confidenceNode.asDouble();
        if (confidence < 0 || confidence > 1) {
            throw new IllegalArgumentException("confidence 超出 0~1 范围");
        }
        String reason = node.hasNonNull("reason") ? node.get("reason").asText() : "";
        return new LlmVerdict(isResumeNode.asBoolean(), confidence, reason);
    }

    private String decryptBody(String cipher) {
        if (cipher == null || cipher.isEmpty()) {
            return "";
        }
        try {
            return encryptor.decrypt(cipher);
        } catch (Exception e) {
            log.warn("分类读取邮件正文解密失败: {}", e.getMessage());
            return "";
        }
    }

    private String toJson(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values == null ? Collections.emptyList() : values);
        } catch (Exception e) {
            return "[]";
        }
    }

    private String joinRules(List<String> rules) {
        return rules == null || rules.isEmpty() ? "无" : String.join("；", rules);
    }

    private Long currentUserId() {
        Long id = CurrentUserHolder.getUserId();
        if (id == null) {
            throw new BusinessException(401, "未登录");
        }
        return id;
    }

    private long nullToZero(Long value) {
        return value == null ? 0L : value;
    }

    private String cut(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private String abbreviate(String value, int max) {
        if (value == null) {
            return "";
        }
        String flat = value.replaceAll("\\s+", " ").trim();
        return flat.length() <= max ? flat : flat.substring(0, max) + "...";
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private double round(double value) {
        return Math.round(value * 10000D) / 10000D;
    }

    private Double round(Double value) {
        return value == null ? null : round(value.doubleValue());
    }

    /** 单封邮件的分类结论 */
    private record Outcome(Integer aiIsResume, Integer finalIsResume, Double confidence,
                           String source, String reason, String modelId) {
    }

    /** LLM 判定结构化结果 */
    private record LlmVerdict(boolean isResume, double confidence, String reason) {
    }
}
