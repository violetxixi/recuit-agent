package com.recruit.personaltool.dto;

import java.time.LocalDateTime;

/**
 * MCP 远端工具展示对象。
 * <p>
 * {@code inputSchema} 返回解析后的 JSON 对象（解析失败时为 null），
 * 前端展示参数说明，后端据此推导个人工具的参数定义。
 */
public class PersonalMcpToolVO {

    private Long id;
    private Long serverId;
    private String name;
    private String description;
    private Object inputSchema;
    private boolean enabled;
    private LocalDateTime lastSyncTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getServerId() { return serverId; }
    public void setServerId(Long serverId) { this.serverId = serverId; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public Object getInputSchema() { return inputSchema; }
    public void setInputSchema(Object inputSchema) { this.inputSchema = inputSchema; }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public LocalDateTime getLastSyncTime() { return lastSyncTime; }
    public void setLastSyncTime(LocalDateTime lastSyncTime) { this.lastSyncTime = lastSyncTime; }
}
