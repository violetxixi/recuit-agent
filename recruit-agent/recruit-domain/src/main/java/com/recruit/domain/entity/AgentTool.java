package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_recruit_agent_tool")
public class AgentTool {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String toolCode;
    private String toolName;
    private String description;
    private String module;
    private String toolType;
    private Long mcpToolId;
    private String riskLevel;
    private String paramSchema;
    private String resultSchema;
    private String requiredPermission;
    private String allowedRoles;
    private String approvalPolicy;
    private Integer approvalTimeoutHours;
    private Integer rateLimitPerMin;
    private Integer dailyQuota;
    private Integer timeoutMs;
    private String idempotent;
    private String sandboxPolicy;
    private String status;
    private Integer version;
    private LocalDateTime publishedTime;
    private String delFlag;
}
