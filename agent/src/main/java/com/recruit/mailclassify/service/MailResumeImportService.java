package com.recruit.mailclassify.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.recruit.llm.service.AesEncryptor;
import com.recruit.mailbox.entity.UserMailbox;
import com.recruit.mailbox.mapper.UserMailboxMapper;
import com.recruit.mailbox.service.ImapMailClient;
import com.recruit.mailclassify.entity.MailClassification;
import com.recruit.mailclassify.mapper.MailClassificationMapper;
import com.recruit.mailsync.entity.MailMessage;
import com.recruit.mailsync.mapper.MailMessageMapper;
import com.recruit.resume.entity.Resume;
import com.recruit.resume.mapper.ResumeMapper;
import com.recruit.resume.service.ResumeService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 邮件 → 简历 导入服务。
 * <p>
 * 解决"分类已判定为简历、但简历管理看不到"的断链问题：
 * <ol>
 *   <li>分类自动通过或人工审核确认为简历后异步触发；</li>
 *   <li>从 mail_message 取附件名，按需回源 IMAP 下载附件（同步阶段不存附件内容）；</li>
 *   <li>复用 {@link ResumeService#importFromEmail} 落盘 + 解析，生成简历记录；</li>
 *   <li>回写 mail_classification.import_status / resume_id，失败/跳过保留原因；</li>
 *   <li>(user_id, source_mail_id) 唯一索引 + 前置查询保证同一封邮件只导入一次。</li>
 * </ol>
 * 导入使用独立线程池，任何异常都不影响分类与同步主流程。
 */
@Service
public class MailResumeImportService {

    private static final Logger log = LoggerFactory.getLogger(MailResumeImportService.class);

    public static final String STATUS_NOT_IMPORTED = "NOT_IMPORTED";
    public static final String STATUS_IMPORTED = "IMPORTED";
    public static final String STATUS_SKIPPED = "SKIPPED";
    public static final String STATUS_FAILED = "FAILED";

    /** 可解析的简历附件扩展名，与 ResumeFileStorage 保持一致 */
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("pdf", "doc", "docx", "jpg", "jpeg", "png");
    /** 明显不是简历的图片名关键词（二维码/图标/头像等），避免误导入 */
    private static final Set<String> IGNORED_IMAGE_KEYWORDS = Set.of(
            "二维码", "qr", "icon", "logo", "头像", "avatar", "签名", "signature");
    /** 图片附件最小字节数：低于该值多为二维码/图标，不作为简历导入 */
    private static final long MIN_IMAGE_BYTES = 20 * 1024L;

    private final MailClassificationMapper classificationMapper;
    private final MailMessageMapper messageMapper;
    private final UserMailboxMapper mailboxMapper;
    private final AesEncryptor encryptor;
    private final ImapMailClient imapClient;
    private final ResumeService resumeService;
    private final ResumeMapper resumeMapper;

    /** 导入专用线程池：与分类/同步隔离，队列满直接标记失败，不阻塞调用方 */
    private final ExecutorService executor;

    public MailResumeImportService(MailClassificationMapper classificationMapper,
                                   MailMessageMapper messageMapper,
                                   UserMailboxMapper mailboxMapper,
                                   AesEncryptor encryptor,
                                   ImapMailClient imapClient,
                                   ResumeService resumeService,
                                   ResumeMapper resumeMapper) {
        this.classificationMapper = classificationMapper;
        this.messageMapper = messageMapper;
        this.mailboxMapper = mailboxMapper;
        this.encryptor = encryptor;
        this.imapClient = imapClient;
        this.resumeService = resumeService;
        this.resumeMapper = resumeMapper;
        this.executor = new ThreadPoolExecutor(
                2, 2, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(200),
                runnable -> {
                    Thread thread = new Thread(runnable, "mail-resume-import");
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    /** 异步触发导入（分类自动通过 / 人工审核通过后调用） */
    public void triggerAsync(Long userId, Long mailId) {
        if (userId == null || mailId == null) {
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    importForMail(userId, mailId);
                } catch (Exception e) {
                    log.warn("简历导入异常 userId={}, mailId={}: {}", userId, mailId, e.getMessage());
                    markFailed(userId, mailId, "导入异常：" + e.getMessage());
                }
            });
        } catch (RejectedExecutionException e) {
            log.warn("简历导入队列已满 userId={}, mailId={}", userId, mailId);
            markFailed(userId, mailId, "导入队列繁忙，请稍后重试");
        }
    }

    /**
     * 同步导入一封已判定为简历的邮件（也用于回溯补偿）。
     * <p>
     * 返回导入状态，便于单元测试与回溯统计；不抛出业务异常。
     *
     * @return IMPORTED / SKIPPED / FAILED；未满足导入条件（非简历、已导入）返回 null
     */
    public String importForMail(Long userId, Long mailId) {
        MailClassification classification = findByMailId(mailId);
        if (classification == null || !userId.equals(classification.getUserId())) {
            return null;
        }
        if (!Integer.valueOf(1).equals(classification.getIsResume())) {
            return null;
        }
        if (STATUS_IMPORTED.equals(classification.getImportStatus())) {
            return STATUS_IMPORTED;
        }

        MailMessage mail = messageMapper.selectById(mailId);
        if (mail == null || !userId.equals(mail.getUserId())) {
            return null;
        }

        // 幂等：同一封邮件已生成简历时直接回写分类，避免重复导入
        Resume existing = findResumeBySourceMail(userId, mailId);
        if (existing != null) {
            markImported(classification.getId(), existing.getId());
            return STATUS_IMPORTED;
        }

        String fileName = pickAttachment(mail.getAttachmentNames());
        if (fileName == null) {
            return skipped(classification.getId(), "未找到可解析的简历附件（仅支持 pdf/doc/docx/jpg/jpeg/png）");
        }

        UserMailbox box = mailboxMapper.selectById(mail.getMailboxId());
        if (!isImapConfigured(box)) {
            return failed(classification.getId(), "该邮箱未配置 IMAP，无法拉取附件");
        }
        if (mail.getUid() == null) {
            return failed(classification.getId(), "邮件缺少 IMAP UID，无法定位附件");
        }

        byte[] content;
        try {
            content = imapClient.downloadAttachment(toConfig(box), mail.getUid(), fileName);
        } catch (Exception e) {
            log.warn("下载简历附件失败 userId={}, mailId={}, file={}, error={}",
                    userId, mailId, fileName, e.getMessage());
            return failed(classification.getId(), "拉取附件失败：" + e.getMessage());
        }
        if (content == null) {
            return skipped(classification.getId(), "IMAP 中未找到附件：" + fileName);
        }
        if (isImage(fileName) && content.length < MIN_IMAGE_BYTES) {
            return skipped(classification.getId(), "图片附件过小（" + content.length + " 字节），疑似二维码/图标，未导入");
        }

        try {
            Resume resume = resumeService.importFromEmail(userId, fileName, content, mailId);
            markImported(classification.getId(), resume.getId());
            log.info("邮件简历导入成功 userId={}, mailId={}, resumeId={}, parseStatus={}",
                    userId, mailId, resume.getId(), resume.getParseStatus());
            return STATUS_IMPORTED;
        } catch (DuplicateKeyException e) {
            // 并发导入：唯一索引兜底，读取已存在记录
            Resume created = findResumeBySourceMail(userId, mailId);
            if (created != null) {
                markImported(classification.getId(), created.getId());
                return STATUS_IMPORTED;
            }
            return failed(classification.getId(), "简历已存在但读取失败，请稍后重试");
        } catch (Exception e) {
            log.warn("邮件简历入库失败 userId={}, mailId={}: {}", userId, mailId, e.getMessage());
            return failed(classification.getId(), "简历入库失败：" + e.getMessage());
        }
    }

    // ==================== 附件选择 / 配置解析 ====================

    /** 从逗号分隔的附件名中挑第一个可解析的简历附件 */
    private String pickAttachment(String attachmentNames) {
        if (attachmentNames == null || attachmentNames.isBlank()) {
            return null;
        }
        for (String part : attachmentNames.split(",")) {
            String name = part.trim();
            if (name.isEmpty() || !ALLOWED_EXTENSIONS.contains(extensionOf(name))) {
                continue;
            }
            // 二维码/图标/头像等图片不作为简历
            if (isImage(name)) {
                String lower = name.toLowerCase(Locale.ROOT);
                boolean ignored = IGNORED_IMAGE_KEYWORDS.stream().anyMatch(lower::contains);
                if (ignored) {
                    continue;
                }
            }
            return name;
        }
        return null;
    }

    private String extensionOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 || dot == fileName.length() - 1
                ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private boolean isImage(String fileName) {
        String ext = extensionOf(fileName);
        return "jpg".equals(ext) || "jpeg".equals(ext) || "png".equals(ext);
    }

    private boolean isImapConfigured(UserMailbox box) {
        return box != null
                && box.getImapHost() != null && !box.getImapHost().isBlank()
                && box.getImapPasswordCipher() != null && !box.getImapPasswordCipher().isBlank();
    }

    /** user_mailbox → IMAP 连接参数（密码只在内存解密，不落日志） */
    private ImapMailClient.MailConfig toConfig(UserMailbox box) {
        String username = box.getImapUsername() == null || box.getImapUsername().isBlank()
                ? box.getEmail() : box.getImapUsername();
        int port = box.getImapPort() == null ? 993 : box.getImapPort();
        boolean ssl = box.getImapSsl() == null || box.getImapSsl() == 1;
        return new ImapMailClient.MailConfig(box.getImapHost(), port, ssl, username,
                encryptor.decrypt(box.getImapPasswordCipher()));
    }

    // ==================== 状态回写 ====================

    private MailClassification findByMailId(Long mailId) {
        return classificationMapper.selectOne(new QueryWrapper<MailClassification>()
                .eq("mail_id", mailId).last("limit 1"));
    }

    private Resume findResumeBySourceMail(Long userId, Long mailId) {
        return resumeMapper.selectOne(new QueryWrapper<Resume>()
                .eq("user_id", userId).eq("source_mail_id", mailId).last("limit 1"));
    }

    private void markImported(Long classificationId, Long resumeId) {
        updateStatus(classificationId, STATUS_IMPORTED, null, resumeId);
    }

    private String skipped(Long classificationId, String reason) {
        updateStatus(classificationId, STATUS_SKIPPED, reason, null);
        log.info("邮件简历导入跳过 classificationId={}, reason={}", classificationId, reason);
        return STATUS_SKIPPED;
    }

    private String failed(Long classificationId, String reason) {
        updateStatus(classificationId, STATUS_FAILED, reason, null);
        log.warn("邮件简历导入失败 classificationId={}, reason={}", classificationId, reason);
        return STATUS_FAILED;
    }

    private void updateStatus(Long classificationId, String status, String error, Long resumeId) {
        UpdateWrapper<MailClassification> update = new UpdateWrapper<>();
        update.eq("id", classificationId)
                .set("import_status", status)
                .set("import_error", error)
                .set("import_time", LocalDateTime.now())
                .set("update_time", LocalDateTime.now());
        if (resumeId != null) {
            update.set("resume_id", resumeId).set("synced_to_resume", 1);
        }
        classificationMapper.update(null, update);
    }

    /** 队列满等无法进入异步任务时按 mailId 找到分类记录标记失败 */
    private void markFailed(Long userId, Long mailId, String reason) {
        MailClassification classification = findByMailId(mailId);
        if (classification != null && userId.equals(classification.getUserId())) {
            failed(classification.getId(), reason);
        }
    }
}
