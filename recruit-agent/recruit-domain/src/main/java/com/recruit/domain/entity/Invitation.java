package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_recruit_invitation")
public class Invitation {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private Long matchId;
    private Long candidateId;
    private Long jobId;
    private Long accountId;
    private Long templateId;
    private String toEmail;
    private String subject;
    private String bodySnapshot;
    private LocalDateTime interviewTime;
    private String timezone;
    private String interviewMode;
    private String location;
    private String interviewer;
    private String status;
    private Long approvalUserId;
    private LocalDateTime approvalTime;
    private String approvalComment;
    private String smtpMessageId;
    private LocalDateTime sentTime;
    private Integer retryCount;
    private LocalDateTime nextRetryTime;
    private String lastError;
    private Integer version;
    private String icsContent;
    private String unsubscribeToken;
    private String confirmToken;
    private String responseStatus;
    private LocalDateTime responseTime;
    private String responseNote;
    /** 外部日历提供方：CALDAV / FEISHU */
    private String calendarProvider;
    /** 外部日历事件 ID 或 CalDAV 资源地址 */
    private String calendarEventId;
    private LocalDateTime calendarSyncTime;
    /** 外部日历状态：ACTIVE/CANCELLED/DELETED */
    private String calendarStatus;
    private LocalDateTime replyTime;
    private Long createBy;
    private Long updateBy;
    private LocalDateTime createTime;
    private String delFlag;
}
