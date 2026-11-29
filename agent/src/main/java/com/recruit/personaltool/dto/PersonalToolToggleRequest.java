package com.recruit.personaltool.dto;

/**
 * 启用/停用个人工具（或 MCP 远端工具）的入参。
 */
public class PersonalToolToggleRequest {

    private Boolean enabled;

    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
}
