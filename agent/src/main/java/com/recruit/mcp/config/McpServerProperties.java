package com.recruit.mcp.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 本地 MCP（Model Context Protocol）服务配置，对应 application.yml 中 mcp.server.*。
 * <p>
 * MCP 服务复用主应用的 Tomcat 端口与 context-path：
 * 默认访问地址为 {@code http://localhost:8080/recruit/mcp}（即 server.port + context-path + endpoint）。
 * 不额外占用端口，避免本地需要同时维护多个服务实例。
 */
@ConfigurationProperties(prefix = "mcp.server")
public class McpServerProperties {

    /** 是否启用 MCP 端点（关闭后 /mcp 不再注册，其他业务不受影响） */
    private boolean enabled = true;

    /** 服务名，会出现在 initialize 的 serverInfo.name 中 */
    private String name = "recruit-agent-mcp";

    /** 服务版本，会出现在 serverInfo.version 中 */
    private String version = "1.0.0";

    /** 服务端支持的最新 MCP 协议版本；客户端请求的版本受支持时按客户端版本响应 */
    private String protocolVersion = "2025-06-18";

    /** initialize 返回给客户端的说明文本（客户端可展示给用户/模型） */
    private String instructions = "本服务是 MCP 协议实验端点，仅提供 echo、当前时间与服务信息，不承载业务 Agent 工具；招聘业务能力请通过 /recruit/llm 聊天接口使用。";

    /** 对外展示的端点路径（仅用于文档与资源展示，实际映射见 McpController） */
    private String endpoint = "/recruit/mcp";

    /**
     * 是否强制校验 Mcp-Session-Id。
     * <p>
     * 默认 false：本地调试与简单客户端（如手写 curl）即使不携带会话头也能调用；
     * 设为 true 时严格按照 Streamable HTTP 规范：initialize 之后必须携带服务端下发的会话头。
     */
    private boolean requireSession = false;

    /**
     * 可选的本地访问令牌。
     * <p>
     * 非空时要求请求头 {@code X-MCP-Token} 与之完全一致，否则返回 401。
     * 不使用 Authorization 头，避免与项目现有的 JWT 过滤器冲突。默认空表示不鉴权（仅限本机使用）。
     */
    private String authToken = "";

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }

    public String getProtocolVersion() { return protocolVersion; }
    public void setProtocolVersion(String protocolVersion) { this.protocolVersion = protocolVersion; }

    public String getInstructions() { return instructions; }
    public void setInstructions(String instructions) { this.instructions = instructions; }

    public String getEndpoint() { return endpoint; }
    public void setEndpoint(String endpoint) { this.endpoint = endpoint; }

    public boolean isRequireSession() { return requireSession; }
    public void setRequireSession(boolean requireSession) { this.requireSession = requireSession; }

    public String getAuthToken() { return authToken; }
    public void setAuthToken(String authToken) { this.authToken = authToken; }
}
