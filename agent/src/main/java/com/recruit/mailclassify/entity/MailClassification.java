package com.recruit.mailclassify.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 邮件分类结果（同时承担"全链路判定日志"职责），对应表 mail_classification。
 * <p>
 * 关键字段含义：
 * <ul>
 *   <li>{@code aiIsResume}：模型/规则的初步判定（1=简历 0=非简历 null=无法判定）；</li>
 *   <li>{@code isResume}：最终分类结果。待人工审核时为 null，审核或自动通过后才落值；</li>
 *   <li>{@code confidence}：判定置信度（0~1），低于阈值即转人工；</li>
 *   <li>{@code judgeSource}：RULE（规则直判）/ LLM（模型判定）/ NONE（无可用模型等降级）；</li>
 *   <li>{@code status}：AUTO_APPROVED / PENDING_REVIEW / MANUAL_APPROVED / MANUAL_REJECTED；</li>
 *   <li>{@code syncedToResume}：人工审核结果是否已同步到简历系统（本项目暂无外部简历系统，用本地标记表示）。</li>
 * </ul>
 * 每封邮件只保留一条记录（mail_id 唯一），重复同步不会产生重复分类。
 */
@TableName("mail_classification")
public class MailClassification {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** mail_message.id */
    private Long mailId;
    /** 所属绑定邮箱 user_mailbox.id */
    private Long mailboxId;
    /** 邮件归属用户，所有查询都必须带此条件，避免越权 */
    private Long userId;

    /** 以下为邮件信息快照：脱离 mail_message 也能展示分类上下文 */
    private String subject;
    private String fromName;
    private String fromAddr;
    private String attachmentNames;

    /** AI 初步判定：1=简历 0=非简历 null=无法判定（转人工时仍保留，便于统计模型准确率） */
    private Integer aiIsResume;
    /** 最终分类结果：1=简历 0=非简历 null=待人工审核 */
    private Integer isResume;
    /** 判定置信度 0~1 */
    private Double confidence;
    /** RULE / LLM / NONE */
    private String judgeSource;
    /** 人类可读的判定依据 */
    private String reason;
    /** 命中的规则（JSON 数组字符串） */
    private String matchedRules;
    /** AUTO_APPROVED / PENDING_REVIEW / MANUAL_APPROVED / MANUAL_REJECTED */
    private String status;
    /** LLM 判定使用的模型标识（规则判定时为空） */
    private String modelId;
    /** 本次分类耗时（毫秒），用于性能分析 */
    private Integer costMs;
    /** 1=结果已同步到简历系统（本地标记） */
    private Integer syncedToResume;

    private Long reviewBy;
    private LocalDateTime reviewTime;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getMailId() { return mailId; }
    public void setMailId(Long mailId) { this.mailId = mailId; }

    public Long getMailboxId() { return mailboxId; }
    public void setMailboxId(Long mailboxId) { this.mailboxId = mailboxId; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }

    public String getFromName() { return fromName; }
    public void setFromName(String fromName) { this.fromName = fromName; }

    public String getFromAddr() { return fromAddr; }
    public void setFromAddr(String fromAddr) { this.fromAddr = fromAddr; }

    public String getAttachmentNames() { return attachmentNames; }
    public void setAttachmentNames(String attachmentNames) { this.attachmentNames = attachmentNames; }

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

    public Long getReviewBy() { return reviewBy; }
    public void setReviewBy(Long reviewBy) { this.reviewBy = reviewBy; }

    public LocalDateTime getReviewTime() { return reviewTime; }
    public void setReviewTime(LocalDateTime reviewTime) { this.reviewTime = reviewTime; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
