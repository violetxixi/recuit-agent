package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.recruit.common.util.MaskUtil;
import com.recruit.domain.entity.MailMessage;
import com.recruit.domain.entity.Resume;
import com.recruit.infra.mapper.MailMessageMapper;
import com.recruit.infra.mapper.ResumeMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据留存清理：按配置月数分批匿名化邮件正文与简历原文，保留结构化数据与最小审计。
 * 不物理删除，避免误删；删除权请求走 P2 的不可逆流程。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RetentionService {

    private final MailMessageMapper mailMessageMapper;
    private final ResumeMapper resumeMapper;
    private final TaskService taskService;
    private final ConfigService configService;
    private final AuditService auditService;
    private final RecruitMetrics recruitMetrics;

    @Transactional
    public Map<String, Object> purge(boolean dryRun) {
        int mailMonths = configService.getInt("retention.mail.months", 24);
        int resumeMonths = configService.getInt("retention.resume.months", 12);
        int batch = configService.getInt("retention.purge.batch", 500);
        LocalDateTime mailCutoff = LocalDateTime.now().minusMonths(mailMonths);
        LocalDateTime resumeCutoff = LocalDateTime.now().minusMonths(resumeMonths);

        List<MailMessage> mails = mailMessageMapper.selectList(new LambdaQueryWrapper<MailMessage>()
                .eq(MailMessage::getDelFlag, "0")
                .isNotNull(MailMessage::getBodyText)
                .lt(MailMessage::getReceivedTime, mailCutoff)
                .last("LIMIT " + batch));
        List<Resume> resumes = resumeMapper.selectList(new LambdaQueryWrapper<Resume>()
                .eq(Resume::getDelFlag, "0")
                .isNotNull(Resume::getRawText)
                .lt(Resume::getParseTime, resumeCutoff)
                .last("LIMIT " + batch));

        Long taskId = null;
        if (!dryRun) {
            var task = taskService.create("RETENTION_PURGE", "RETENTION", null,
                    "retention-" + LocalDate.now(), Map.of("mailMonths", mailMonths, "resumeMonths", resumeMonths));
            taskId = task.getId();
            taskService.markRunning(taskId);
            for (MailMessage mail : mails) {
                // 显式 set null，绕过 MyBatis-Plus 默认忽略 null 的更新策略
                mailMessageMapper.update(null, new LambdaUpdateWrapper<MailMessage>()
                        .eq(MailMessage::getId, mail.getId())
                        .set(MailMessage::getBodyText, null)
                        .set(MailMessage::getFromAddr, MaskUtil.maskEmail(mail.getFromAddr()))
                        .set(MailMessage::getClassifyStatus, "ARCHIVED"));
            }
            for (Resume resume : resumes) {
                resumeMapper.update(null, new LambdaUpdateWrapper<Resume>()
                        .eq(Resume::getId, resume.getId())
                        .set(Resume::getRawText, null)
                        .set(Resume::getEvidenceJson, null));
            }
            taskService.markSuccess(taskId);
            auditService.record("RETENTION", "PURGE", "RETENTION", String.valueOf(taskId),
                    "SUCCESS", Map.of("mails", mails.size(), "resumes", resumes.size()), null);
            recruitMetrics.retentionPurged(mails.size(), resumes.size());
            log.info("留存清理完成：邮件 {} 封，简历 {} 份", mails.size(), resumes.size());
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("dryRun", dryRun);
        result.put("mailCutoff", mailCutoff.toString());
        result.put("resumeCutoff", resumeCutoff.toString());
        result.put("mails", mails.size());
        result.put("resumes", resumes.size());
        result.put("taskId", taskId);
        return result;
    }
}
