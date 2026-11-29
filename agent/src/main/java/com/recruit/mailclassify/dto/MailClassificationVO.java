package com.recruit.mailclassify.dto;

import java.time.LocalDateTime;

/**
 * 分类记录列表项：分类结果 + 邮件摘要，供人工审核列表展示。
 */
public class MailClassificationVO {

    private Long id;
    private Long mailId;
    private Long mailboxId;

    /** 邮件快照信息 */
    private String subject;
    private String fromName;
    private String fromAddr;
    private String attachmentNames;
    private String snippet;
    private LocalDateTime receivedAt;

    /** 分类结果 */
    private Integer aiIsResume;
    private Integer isResume;
    private Double confidence;
    private String judgeSource;
    private String reason;
    private String matchedRules;
    private String status;
    private String modelId;
    private Integer costMs;
    private Integer syncedToResume;
    /** 导入生成的简历 id；未导入为空 */
    private Long resumeId;
    /** 导入状态：NOT_IMPORTED / IMPORTED / SKIPPED / FAILED */
    private String importStatus;
    /** 导入跳过/失败原因 */
    private String importError;
    /** 最近一次导入尝试时间 */
    private LocalDateTime importTime;
    private LocalDateTime reviewTime;
    private LocalDateTime createTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getMailId() { return mailId; }
    public void setMailId(Long mailId) { this.mailId = mailId; }

    public Long getMailboxId() { return mailboxId; }
    public void setMailboxId(Long mailboxId) { this.mailboxId = mailboxId; }

    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }

    public String getFromName() { return fromName; }
    public void setFromName(String fromName) { this.fromName = fromName; }

    public String getFromAddr() { return fromAddr; }
    public void setFromAddr(String fromAddr) { this.fromAddr = fromAddr; }

    public String getAttachmentNames() { return attachmentNames; }
    public void setAttachmentNames(String attachmentNames) { this.attachmentNames = attachmentNames; }

    public String getSnippet() { return snippet; }
    public void setSnippet(String snippet) { this.snippet = snippet; }

    public LocalDateTime getReceivedAt() { return receivedAt; }
    public void setReceivedAt(LocalDateTime receivedAt) { this.receivedAt = receivedAt; }

    public Integer getAiIsResume() { return aiIsResume; }
    public void setAiIsResume(Integer aiIsResume) { this.aiIsResume = aiIsResume; }

    public Integer getIsResume() { return isResume; }
    public void setIsResume(Integer isResume) { this.isResume = isResume; }

    public Double getConfidence() { return confidence; }
    public void setConfidence(Double confidence) { this.confidence = confidence; }

    public String getJudgeSource() { return judgeSource; }
    public void setJudgeSource(String judgeSource) { this.judgeSource = judgeSource; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public String getMatchedRules() { return matchedRules; }
    public void setMatchedRules(String matchedRules) { this.matchedRules = matchedRules; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getModelId() { return modelId; }
    public void setModelId(String modelId) { this.modelId = modelId; }

    public Integer getCostMs() { return costMs; }
    public void setCostMs(Integer costMs) { this.costMs = costMs; }

    public Integer getSyncedToResume() { return syncedToResume; }
    public void setSyncedToResume(Integer syncedToResume) { this.syncedToResume = syncedToResume; }

    public Long getResumeId() { return resumeId; }
    public void setResumeId(Long resumeId) { this.resumeId = resumeId; }

    public String getImportStatus() { return importStatus; }
    public void setImportStatus(String importStatus) { this.importStatus = importStatus; }

    public String getImportError() { return importError; }
    public void setImportError(String importError) { this.importError = importError; }

    public LocalDateTime getImportTime() { return importTime; }
    public void setImportTime(LocalDateTime importTime) { this.importTime = importTime; }

    public LocalDateTime getReviewTime() { return reviewTime; }
    public void setReviewTime(LocalDateTime reviewTime) { this.reviewTime = reviewTime; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
}
