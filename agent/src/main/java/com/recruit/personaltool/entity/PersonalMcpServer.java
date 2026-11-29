package com.recruit.personaltool.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 用户配置的 MCP 服务器，对应表 personal_mcp_server。
 * <p>
 * 当前仅支持 MCP 标准中的 Streamable HTTP 传输（JSON-RPC 2.0 over HTTP）。
 * 凭据（Bearer Token / API Key）使用 AES/GCM 加密存储，返回前端时脱敏。
 */
@TableName("personal_mcp_server")
public class PersonalMcpServer {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属用户 id */
    private Long userId;

    /** 服务器名称（用户自定义，用户内唯一，便于在选择工具时识别） */
    private String serverName;

    /** MCP Streamable HTTP 端点地址 */
    private String endpointUrl;

    /** 传输方式，当前固定 STREAMABLE_HTTP */
    private String transport;

    /** 鉴权方式：NONE / BEARER / API_KEY */
    private String authType;

    /** API_KEY 模式下的请求头名，默认 X-API-Key */
    private String authHeader;

    /** AES/GCM 加密后的鉴权凭据 */
    private String secretCipher;

    /** 是否启用：1 启用 0 停用 */
    private Integer enabled;

    /** 连接状态：UNKNOWN / CONNECTED / ERROR */
    private String status;

    /** initialize 返回的服务器名称 */
    private String remoteServerName;

    /** initialize 返回的服务器版本 */
    private String remoteServerVersion;

    /** 协商后的 MCP 协议版本 */
    private String protocolVersion;

    /** 最近一次连通时间 */
    private LocalDateTime lastConnectTime;

    /** 最近一次连接错误（截断保存，便于排障） */
    private String lastError;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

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

    public String getSecretCipher() { return secretCipher; }
    public void setSecretCipher(String secretCipher) { this.secretCipher = secretCipher; }

    public Integer getEnabled() { return enabled; }
    public void setEnabled(Integer enabled) { this.enabled = enabled; }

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
