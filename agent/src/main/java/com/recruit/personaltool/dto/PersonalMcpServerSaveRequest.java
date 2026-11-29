package com.recruit.personaltool.dto;

/**
 * MCP 服务器新增/编辑入参。
 * <p>
 * 编辑时 {@code secret} 留空或回传 {@code ****} 表示不修改原有凭据。
 */
public class PersonalMcpServerSaveRequest {

    private String serverName;
    private String endpointUrl;
    private String authType;
    private String authHeader;
    private String secret;
    private Boolean enabled;

    public String getServerName() { return serverName; }
    public void setServerName(String serverName) { this.serverName = serverName; }

    public String getEndpointUrl() { return endpointUrl; }
    public void setEndpointUrl(String endpointUrl) { this.endpointUrl = endpointUrl; }

    public String getAuthType() { return authType; }
    public void setAuthType(String authType) { this.authType = authType; }

    public String getAuthHeader() { return authHeader; }
    public void setAuthHeader(String authHeader) { this.authHeader = authHeader; }

    public String getSecret() { return secret; }
    public void setSecret(String secret) { this.secret = secret; }

    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
}
