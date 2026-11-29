package com.recruit.personaltool.dto;

import java.time.LocalDateTime;

/**
 * MCP 服务器展示对象。
 * <p>
 * 只返回脱敏后的凭据状态；{@code lastError} 为远端连接失败原因（已截断）。
 */
public class PersonalMcpServerVO {

    private Long id;
    private String serverName;
    private String endpointUrl;
    private String transport;
    private String authType;
    private String authHeader;
    private boolean hasSecret;
    private String secretMasked;
    private boolean enabled;
    /** UNKNOWN / CONNECTED / ERROR */
    private String status;
    private String remoteServerName;
    private String remoteServerVersion;
    private String protocolVersion;
    private LocalDateTime lastConnectTime;
    private String lastError;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getServerName() { return serverName; }
    public void setServerName(String serverName) { this.serverName = serverName; }

    public String getEndpointUrl() { return endpointUrl; }
    public void setEndpointUrl(String endpointUrl) { this.endpointUrl = endpointUrl; }

    public String getTransport() { return transport; }
    public void setTransport(String transport) { this.transport = transport; }

    public String getAuthType() { return authType; }
    public void setAuthType(String authType) { this.authType = authType; }

    public String getAuthHeader() { return authHeader; }
    public void setAuthHeader(String authHeader) { this.authHeader = authHeader; }

    public boolean isHasSecret() { return hasSecret; }
    public void setHasSecret(boolean hasSecret) { this.hasSecret = hasSecret; }

    public String getSecretMasked() { return secretMasked; }
    public void setSecretMasked(String secretMasked) { this.secretMasked = secretMasked; }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getRemoteServerName() { return remoteServerName; }
    public void setRemoteServerName(String remoteServerName) { this.remoteServerName = remoteServerName; }

    public String getRemoteServerVersion() { return remoteServerVersion; }
    public void setRemoteServerVersion(String remoteServerVersion) { this.remoteServerVersion = remoteServerVersion; }

    public String getProtocolVersion() { return protocolVersion; }
    public void setProtocolVersion(String protocolVersion) { this.protocolVersion = protocolVersion; }

    public LocalDateTime getLastConnectTime() { return lastConnectTime; }
    public void setLastConnectTime(LocalDateTime lastConnectTime) { this.lastConnectTime = lastConnectTime; }

    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
