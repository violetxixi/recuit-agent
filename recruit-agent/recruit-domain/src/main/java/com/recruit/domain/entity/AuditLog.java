package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_recruit_audit_log")
public class AuditLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String eventType;
    private Long operatorId;
    private String operatorName;
    private String roles;
    private String ip;
    private String userAgent;
    private String objectType;
    private String objectId;
    private String action;
    private String result;
    private String failReason;
    private String paramsMasked;
    private String traceId;
    private LocalDateTime eventTime;
}
