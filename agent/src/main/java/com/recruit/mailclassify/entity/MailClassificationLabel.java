package com.recruit.mailclassify.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 分类标注回流数据，对应表 mail_classification_label。
 * <p>
 * 每条记录都是一条可用于模型迭代的标注样本：
 * <ul>
 *   <li>AUTO：模型（规则/LLM）自动给出的结果；</li>
 *   <li>MANUAL：人工审核确认的结果，覆盖同邮件的自动标注，作为真值使用。</li>
 * </ul>
 * 通过对比同一封邮件的 AUTO 与 MANUAL 标签即可统计自动分类准确率。
 */
@TableName("mail_classification_label")
public class MailClassificationLabel {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long mailId;
    private Long classificationId;
    /** 所属邮箱：全量重扫清理本地副本时按邮箱一并清理标注 */
    private Long mailboxId;
    private Long userId;

    /** 标注结果：1=简历 0=非简历 */
    private Integer label;
    /** AUTO / MANUAL */
    private String labelSource;
    private Double confidence;
    /** 人工标注人 user_id */
    private Long operatorId;

    private LocalDateTime createTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getMailId() { return mailId; }
    public void setMailId(Long mailId) { this.mailId = mailId; }

    public Long getClassificationId() { return classificationId; }
    public void setClassificationId(Long classificationId) { this.classificationId = classificationId; }

    public Long getMailboxId() { return mailboxId; }
    public void setMailboxId(Long mailboxId) { this.mailboxId = mailboxId; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public Integer getLabel() { return label; }
    public void setLabel(Integer label) { this.label = label; }

    public String getLabelSource() { return labelSource; }
    public void setLabelSource(String labelSource) { this.labelSource = labelSource; }

    public Double getConfidence() { return confidence; }
    public void setConfidence(Double confidence) { this.confidence = confidence; }

    public Long getOperatorId() { return operatorId; }
    public void setOperatorId(Long operatorId) { this.operatorId = operatorId; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
}
