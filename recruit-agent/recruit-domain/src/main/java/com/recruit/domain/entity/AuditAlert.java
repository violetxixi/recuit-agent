package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 审计告警：高风险调用、越权、失败突增等异常。
 */
@Data
@TableName("t_recruit_audit_alert")
public class AuditAlert {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String alertType;
    private String level;
    private String eventType;
    private String objectType;
    private String objectId;
    private String message;
    private String status;
    private LocalDateTime createTime;
}
