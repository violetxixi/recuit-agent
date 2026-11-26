package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 从 MCP Server 发现并登记的工具。
 */
@Data
@TableName("t_recruit_mcp_tool")
public class McpTool {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private Long serverId;
    private String toolName;
    private String namespacedCode;
    private String description;
    private String paramSchema;
    private String resultSchema;
    private String schemaHash;
    private String riskLevel;
    private String authorized;
    private String status;
    private LocalDateTime lastDiscoverTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
