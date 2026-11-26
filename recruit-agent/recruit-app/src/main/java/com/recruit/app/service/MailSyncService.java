package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.common.util.MaskUtil;
import com.recruit.domain.entity.Invitation;
import com.recruit.domain.entity.MailAccount;
import com.recruit.domain.entity.MailAttachment;
import com.recruit.domain.entity.MailMessage;
import com.recruit.domain.enums.MailStatus;
import com.recruit.infra.mail.MailGateway;
import com.recruit.infra.mapper.InvitationMapper;
import com.recruit.infra.mapper.MailAccountMapper;
import com.recruit.infra.mapper.MailAttachmentMapper;
import com.recruit.infra.mapper.MailMessageMapper;
import com.recruit.infra.storage.StorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 邮件同步：增量拉取 → 附件落库 → 分类 → 触发解析。
 * 单账户串行，失败隔离（SSD 2.3 / 4.2）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MailSyncService {

    private final MailAccountMapper mailAccountMapper;
    private final MailMessageMapper mailMessageMapper;
    private final MailAttachmentMapper mailAttachmentMapper;
    private final MailGateway mailGateway;
    private final MailClassifyService classifyService;
    private final ResumeParseService resumeParseService;
    private final StorageService storageService;
    private final ConfigService configService;
    private final TaskService taskService;
    private final MailOAuthService mailOAuthService;
    private final InvitationMapper invitationMapper;
    private final AuditService auditService;
    private final RecruitMetrics recruitMetrics;
    private final Executor recruitExecutor;

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    public void syncAsync(Long accountId, Long taskId) {
        recruitExecutor.execute(() -> {
            taskService.markRunning(taskId);
            try {
                int fetched = syncNow(accountId);
                taskService.markSuccess(taskId);
                log.info("邮箱 {} 同步完成，新增 {} 封", accountId, fetched);
            } catch (Exception e) {
                taskService.markFailed(taskId, "MAIL_SYNC_FAILED", e.getMessage());
                log.error("邮箱 {} 同步失败: {}", accountId, e.getMessage());
            }
        });
    }

    public int syncNow(Long accountId) {
        MailAccount account = mailAccountMapper.selectById(accountId);
        if (account == null) {
            throw new IllegalStateException("邮箱账户不存在");
        }
        try {
            String password = mailOAuthService.credential(account);
            int batch = configService.getInt("mail.sync.batch.size", 50);
            long lastUid = account.getLastUid() == null ? 0L : account.getLastUid();
            List<MailGateway.FetchedMail> mails = mailGateway.fetch(account, password, lastUid, batch);
            int fetched = 0;
            long maxUid = lastUid;
            for (MailGateway.FetchedMail fetchedMail : mails) {
                if (persist(account, fetchedMail)) {
                    fetched++;
                }
                if (fetchedMail.getUid() != null) {
                    maxUid = Math.max(maxUid, fetchedMail.getUid());
                }
            }
            account.setLastUid(maxUid);
            account.setLastSyncTime(LocalDateTime.now());
            account.setLastSyncStatus("SUCCESS");
            account.setLastError(null);
            mailAccountMapper.updateById(account);
            recruitMetrics.mailFetched(fetched);
            return fetched;
        } catch (Exception e) {
            account.setLastSyncTime(LocalDateTime.now());
            account.setLastSyncStatus("FAILED");
            account.setLastError(truncate(e.getMessage()));
            mailAccountMapper.updateById(account);
            throw e;
        }
    }

    private boolean persist(MailAccount account, MailGateway.FetchedMail fetched) {
        Long exists = mailMessageMapper.selectCount(new LambdaQueryWrapper<MailMessage>()
                .eq(MailMessage::getAccountId, account.getId())
                .eq(MailMessage::getMessageId, fetched.getMessageId()));
        if (exists != null && exists > 0) {
            return false;
        }
        MailMessage mail = new MailMessage();
        mail.setAccountId(account.getId());
        mail.setMessageId(fetched.getMessageId());
        mail.setUid(fetched.getUid());
        mail.setSubject(truncateText(fetched.getSubject(), 500));
        mail.setFromAddr(fetched.getFromAddr());
        mail.setFromName(fetched.getFromName());
        mail.setToAddr(account.getAccountEmail());
        mail.setSentTime(fetched.getSentTime());
        mail.setReceivedTime(fetched.getReceivedTime() == null ? LocalDateTime.now() : fetched.getReceivedTime());
        mail.setBodyText(truncateText(fetched.getBodyText(), 100_000));
        mail.setHasAttachment(fetched.hasAttachment() ? "1" : "0");
        mail.setClassifyStatus(MailStatus.NEW.name());
        mail.setIsDuplicate("0");
        mailMessageMapper.insert(mail);

        java.util.List<MailAttachment> attachments = new java.util.ArrayList<>();
        for (MailGateway.FetchedAttachment attachment : fetched.getAttachments()) {
            if (attachment.getSize() > 25L * 1024 * 1024) {
                continue;
            }
            MailAttachment entity = new MailAttachment();
            entity.setMailId(mail.getId());
            entity.setFileName(attachment.getFileName());
            entity.setFileExt(extension(attachment.getFileName()));
            entity.setMimeType(truncateText(attachment.getMimeType(), 120));
            entity.setFileSize(attachment.getSize());
            entity.setSha256(MaskUtil.sha256(attachment.getContent()));
            entity.setStorageType("LOCAL");
            entity.setStoragePath(storageService.store(attachment.getContent(),
                    attachment.getFileName(), attachment.getMimeType()));
            entity.setParseStatus("PENDING");
            entity.setIsPrimaryResume(isResumeCandidate(attachment) ? "1" : "0");
            mailAttachmentMapper.insert(entity);
            attachments.add(entity);
        }

        MailClassifyService.ClassifyResult result = classifyService.classify(mail, attachments);
        mail.setClassifyStatus(result.statusOrFallback());
        mail.setClassifyConfidence(result.confidence());
        mail.setClassifyReason(truncateText(result.reason(), 500));
        mail.setJobId(result.jobId());
        mailMessageMapper.updateById(mail);

        if (MailStatus.RESUME.name().equals(result.statusOrFallback())) {
            try {
                resumeParseService.parseMail(mail.getId(), account.getOwnerUserId());
            } catch (Exception e) {
                mail.setClassifyStatus(MailStatus.PARSE_FAILED.name());
                mail.setParseError(truncateText(e.getMessage(), 500));
                mailMessageMapper.updateById(mail);
                log.warn("邮件 {} 简历解析失败: {}", mail.getId(), e.getMessage());
            }
        }
        handleBounce(mail);
        return true;
    }

    /**
     * 退信识别：命中退信特征时，将对应邀约标记为 BOUNCED（M1.5 送达率治理）。
     */
    private void handleBounce(MailMessage mail) {
        String from = mail.getFromAddr() == null ? "" : mail.getFromAddr().toLowerCase(Locale.ROOT);
        String subject = mail.getSubject() == null ? "" : mail.getSubject().toLowerCase(Locale.ROOT);
        boolean bounce = from.contains("mailer-daemon") || from.contains("postmaster")
                || subject.contains("undelivered") || subject.contains("delivery status")
                || subject.contains("mail delivery failed") || subject.contains("退信");
        if (!bounce) {
            return;
        }
        String email = firstEmail(mail.getBodyText());
        if (email == null) {
            email = firstEmail(mail.getSubject());
        }
        if (email == null) {
            return;
        }
        Invitation invitation = invitationMapper.selectOne(new LambdaQueryWrapper<Invitation>()
                .eq(Invitation::getToEmail, email)
                .eq(Invitation::getStatus, "SENT")
                .orderByDesc(Invitation::getId)
                .last("LIMIT 1"));
        if (invitation == null) {
            return;
        }
        invitation.setStatus("BOUNCED");
        invitation.setLastError("邮件退信：" + mail.getSubject());
        invitationMapper.updateById(invitation);
        auditService.record("INVITATION", "BOUNCE", "INVITATION", String.valueOf(invitation.getId()),
                "SUCCESS", Map.of("email", MaskUtil.maskEmail(email), "mailId", mail.getId()), null);
    }

    private String firstEmail(String text) {
        if (text == null) {
            return null;
        }
        Matcher matcher = EMAIL.matcher(text);
        return matcher.find() ? matcher.group() : null;
    }

    private boolean isResumeCandidate(MailGateway.FetchedAttachment attachment) {
        String ext = extension(attachment.getFileName());
        return List.of("pdf", "doc", "docx").contains(ext);
    }

    private String extension(String fileName) {
        if (fileName == null) {
            return null;
        }
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? null : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private String truncateText(String text, int max) {
        return text == null || text.length() <= max ? text : text.substring(0, max);
    }

    private String truncate(String text) {
        return truncateText(text, 500);
    }
}
