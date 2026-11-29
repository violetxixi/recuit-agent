package com.recruit.personaltool.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * MCP 服务器上自动发现的工具快照，对应表 personal_mcp_tool。
 * <p>
 * discover 时从远端 tools/list 拉取并 upsert；个人工具引用 MCP 工具前，
 * 必须先在该表中存在且启用，避免配置了远端已下线的工具。
 */
@TableName("personal_mcp_tool")
public class PersonalMcpTool {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属用户 id（冗余存储，便于按用户隔离查询） */
    private Long userId;

    /** 所属 MCP 服务器 id */
    private Long serverId;

    /** 远端工具名（tools/call 的 name） */
    private String name;

    /** 远端工具描述 */
    private String description;

    /** 远端输入参数 JSON Schema（原样保存，工具下发时转成模型可识别的参数定义） */
    private String inputSchema;

    /** 是否启用该远端工具 */
    private Integer enabled;

    /** 最近一次同步时间 */
    private LocalDateTime lastSyncTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public Long getServerId() { return serverId; }
    public void setServerId(Long serverId) { this.serverId = serverId; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getInputSchema() { return inputSchema; }
    public void setInputSchema(String inputSchema) { this.inputSchema = inputSchema; }

    public Integer getEnabled() { return enabled; }
    public void setEnabled(Integer enabled) { this.enabled = enabled; }

    public LocalDateTime getLastSyncTime() { return lastSyncTime; }
    public void setLastSyncTime(LocalDateTime lastSyncTime) { this.lastSyncTime = lastSyncTime; }
}
