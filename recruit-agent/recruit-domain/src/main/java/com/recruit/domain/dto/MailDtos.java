package com.recruit.domain.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 邮箱账户与邮件 DTO。
 */
public final class MailDtos {

    private MailDtos() {
    }

    public record AccountVerifyRequest(@NotBlank @Email String accountEmail,
                                       @NotBlank String imapHost,
                                       @NotNull Integer imapPort,
                                       Boolean imapSsl,
                                       String folder,
                                       String password) {
    }

    public record AccountSaveRequest(@NotBlank @Email String accountEmail,
                                     String displayName,
                                     @NotBlank String imapHost,
                                     @NotNull Integer imapPort,
                                     Boolean imapSsl,
                                     String folder,
                                     String password,
                                     String consentVersion) {
    }

    public record AccountUpdateRequest(String displayName, String folder, String password, String status) {
    }

    public record AccountVO(Long id, String accountEmail, String displayName, Long ownerUserId,
                            String authType, String imapHost, Integer imapPort, String folder,
                            String status, LocalDateTime lastSyncTime, String lastSyncStatus,
                            String lastError, Long lastUid, boolean syncReady) {
    }

    public record SyncStatusVO(Long accountId, Long lastUid, Long uidValidity,
                               LocalDateTime lastSyncTime, String lastSyncStatus, String lastError) {
    }

    public record SyncResult(Long taskId, String taskNo, String status, int fetched) {
    }

    public record MailQuery(String keyword, String classifyStatus, Long jobId, String fromAddr,
                            String startTime, String endTime, Integer pageNum, Integer pageSize,
                            String tag, String hasAttachment, Long accountId) {
    }

    public record MailVO(Long id, Long accountId, String subject, String fromAddr, String fromName,
                         LocalDateTime receivedTime, String hasAttachment, String classifyStatus,
                         BigDecimal classifyConfidence, String classifyReason, Long jobId,
                         String jobTitle, Long candidateId, Long resumeId, boolean canParse,
                         List<String> tags) {
    }

    public record TagUpdateRequest(List<String> tags) {
    }

    public record AttachmentVO(Long id, String fileName, String fileExt, String mimeType,
                               Long fileSize, String isPrimaryResume, String parseStatus) {
    }

    public record MailDetailVO(MailVO mail, String bodyText, List<AttachmentVO> attachments,
                               List<TimelineVO> timeline) {
    }

    public record TimelineVO(String stage, String status, String message, LocalDateTime time) {
    }

    public record ClassifyRequest(@NotBlank String classifyStatus, Long jobId, String reason) {
    }

    /**
     * 邮件批量操作（P1 FR-MAIL-06）：批量改判 / 批量打标签 / 批量归档。
     */
    public record BatchMailRequest(@NotEmpty List<Long> ids,
                                   @NotBlank String action,
                                   String classifyStatus, Long jobId,
                                   List<String> tags, String reason) {
    }

    public record BatchMailItem(Long mailId, String status, String message) {
    }

    public record BatchMailResult(int total, int success, int failed, List<BatchMailItem> items) {
    }

    public record AttachmentUrlVO(String url, int expireSeconds) {
    }
}
