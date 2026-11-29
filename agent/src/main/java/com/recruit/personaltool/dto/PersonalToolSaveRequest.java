package com.recruit.personaltool.dto;

import java.util.List;
import java.util.Map;

/**
 * 个人工具新增/编辑入参。
 * <p>
 * 三类工具共用：{@code params} 是统一的参数定义，{@code config} 按 {@code toolType} 存不同结构：
 * <ul>
 *   <li>HTTP：method/url/headers/query/bodyTemplate/authType/authHeader/tokenUrl/clientId/responsePath/responseMode；</li>
 *   <li>MCP：serverId/remoteTool；</li>
 *   <li>FUNCTION：template。</li>
 * </ul>
 * {@code secret} 为敏感凭据（API Key / Bearer Token / client_secret），
 * 编辑时不修改请回传 {@code ****} 或留空。
 */
public class PersonalToolSaveRequest {

    private String toolCode;
    private String toolName;
    private String toolType;
    private String description;
    private List<ParamDefinition> params;
    private Map<String, Object> config;
    private String secret;
    private Boolean enabled;
    private Boolean needConfirm;
    private Integer timeoutMs;

    public String getToolCode() { return toolCode; }
    public void setToolCode(String toolCode) { this.toolCode = toolCode; }

    public String getToolName() { return toolName; }
    public void setToolName(String toolName) { this.toolName = toolName; }

    public String getToolType() { return toolType; }
    public void setToolType(String toolType) { this.toolType = toolType; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public List<ParamDefinition> getParams() { return params; }
    public void setParams(List<ParamDefinition> params) { this.params = params; }

    public Map<String, Object> getConfig() { return config; }
    public void setConfig(Map<String, Object> config) { this.config = config; }

    public String getSecret() { return secret; }
    public void setSecret(String secret) { this.secret = secret; }

    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }

    public Boolean getNeedConfirm() { return needConfirm; }
    public void setNeedConfirm(Boolean needConfirm) { this.needConfirm = needConfirm; }

    public Integer getTimeoutMs() { return timeoutMs; }
    public void setTimeoutMs(Integer timeoutMs) { this.timeoutMs = timeoutMs; }
}
