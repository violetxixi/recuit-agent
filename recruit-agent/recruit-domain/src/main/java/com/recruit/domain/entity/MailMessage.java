package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("t_recruit_mail_message")
public class MailMessage {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private Long accountId;
    private String messageId;
    private Long uid;
    private String subject;
    private String fromAddr;
    private String fromName;
    private String toAddr;
    private String ccAddr;
    private LocalDateTime sentTime;
    private LocalDateTime receivedTime;
    private String bodyText;
    private String bodyHtmlSanitized;
    private String hasAttachment;
    private String classifyStatus;
    private BigDecimal classifyConfidence;
    private String classifyReason;
    private String tagsJson;
    private Long jobId;
    private Long candidateId;
    private String isDuplicate;
    private Long duplicateOfId;
    private String parseError;
    private String rawHeaders;
    private String delFlag;
}
