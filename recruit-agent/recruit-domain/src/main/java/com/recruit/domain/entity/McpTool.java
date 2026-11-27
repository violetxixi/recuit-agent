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
    /** 资产类型：TOOL / RESOURCE / PROMPT */
    private String assetType;
    private String toolName;
    private String namespacedCode;
    private String description;
    /** MCP 资源 URI（assetType=RESOURCE 时使用） */
    private String resourceUri;
    /** MCP 提示词名称（assetType=PROMPT 时使用） */
    private String promptName;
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
