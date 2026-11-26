package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("t_recruit_mcp_tool")
public class McpTool {
    @TableId(type = IdType.AUTO)
    private Long id;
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
}
