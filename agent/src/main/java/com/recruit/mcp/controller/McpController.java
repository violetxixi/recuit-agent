package com.recruit.mcp.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.mcp.config.McpServerProperties;
import com.recruit.mcp.protocol.McpProtocolService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MCP Streamable HTTP 传输端点。
 * <p>
 * 端点：{@code POST/GET/DELETE /mcp}（含 context-path 后为 {@code /recruit/mcp}），
 * 复用主应用端口 8080，不额外起服务。
 * <p>
 * 协议交互（MCP 2025-03-26 / 2025-06-18 的 Streamable HTTP）：
 * <ol>
 *   <li>客户端 POST 一条 JSON-RPC 消息；请求（带 id）返回响应，通知（无 id）返回 202；</li>
 *   <li>initialize 响应通过 {@code Mcp-Session-Id} 头下发会话 ID，客户端后续请求需回传；</li>
 *   <li>响应默认 {@code application/json}；若客户端只接受 {@code text/event-stream}，
 *       则以单条 SSE 事件返回同一 JSON-RPC 响应；</li>
 *   <li>DELETE 终止会话（204）；GET 未启用服务端主动推送，按规范返回 405。</li>
 * </ol>
 * 本地调试默认不强制会话（mcp.server.require-session=false），便于用 curl 逐步验证。
 */
@RestController
@ConditionalOnProperty(prefix = "mcp.server", name = "enabled", havingValue = "true", matchIfMissing = true)
public class McpController {

    private static final Logger log = LoggerFactory.getLogger(McpController.class);

    /** MCP 规范定义的会话头 */
    private static final String SESSION_HEADER = "Mcp-Session-Id";
    /** 本地可选令牌头：避开 Authorization，防止被项目的 JWT 过滤器拦截 */
    private static final String TOKEN_HEADER = "X-MCP-Token";

    private final McpProtocolService protocolService;
    private final McpServerProperties properties;
    private final ObjectMapper objectMapper;

    /** 会话表：key=Mcp-Session-Id，value=创建时间戳（本地单实例，无需持久化） */
    private final Map<String, Long> sessions = new ConcurrentHashMap<>();

    public McpController(McpProtocolService protocolService,
                         McpServerProperties properties,
                         ObjectMapper objectMapper) {
        this.protocolService = protocolService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /**
     * 处理客户端到服务端的 JSON-RPC 消息。
     * 使用 String 接收原始请求体，便于把"非法 JSON"转成 JSON-RPC 解析错误而不是 Spring 的 400 页面。
     */
    @PostMapping("/mcp")
    public ResponseEntity<String> handleMessage(
            @RequestBody(required = false) String body,
            @RequestHeader(value = HttpHeaders.ACCEPT, required = false) String accept,
            @RequestHeader(value = SESSION_HEADER, required = false) String sessionId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {

        if (!authorized(token)) {
            return httpError(401, null, -32001, "未授权的 MCP 调用");
        }
        if (body == null || body.isBlank()) {
            return httpError(400, null, -32700, "请求体不能为空");
        }

        JsonNode message;
        try {
            message = objectMapper.readTree(body);
        } catch (Exception e) {
            return httpError(400, null, -32700, "JSON 解析失败：" + e.getMessage());
        }
        if (message == null || !message.isObject()) {
            // MCP 2025-06-18 已移除 JSON-RPC 批量请求，这里只接受单个对象
            return httpError(400, null, -32600, "请求体必须是单个 JSON-RPC 对象");
        }

        String method = message.path("method").asText("");
        boolean request = message.has("id") && !message.get("id").isNull();

        // 通知（notifications/initialized、notifications/cancelled 等）：按规范返回 202，无响应体
        if (!request) {
            if (method.isBlank()) {
                return httpError(400, null, -32600, "通知消息缺少 method");
            }
            return ResponseEntity.status(202).build();
        }

        String newSessionId = null;
        if ("initialize".equals(method)) {
            newSessionId = UUID.randomUUID().toString();
            sessions.put(newSessionId, System.currentTimeMillis());
            log.info("MCP 客户端初始化，分配会话 sessionId={}", newSessionId);
        } else if (properties.isRequireSession()) {
            // 严格模式：initialize 之后必须携带有效会话头
            if (sessionId == null || sessionId.isBlank()) {
                return httpError(400, null, -32600, "缺少 " + SESSION_HEADER);
            }
            if (!sessions.containsKey(sessionId)) {
                return httpError(404, null, -32600, "会话不存在或已过期：" + sessionId);
            }
        }

        JsonNode responseNode = protocolService.dispatch(message);
        String json;
        try {
            json = objectMapper.writeValueAsString(responseNode);
        } catch (Exception e) {
            return httpError(500, null, -32603, "响应序列化失败");
        }

        ResponseEntity.BodyBuilder builder = ResponseEntity.ok();
        if (newSessionId != null) {
            builder.header(SESSION_HEADER, newSessionId);
        }
        // 只有客户端明确只接受 SSE 时才用事件流返回；同时接受 JSON 时优先 JSON，便于调试
        boolean preferSse = accept != null
                && accept.contains(MediaType.TEXT_EVENT_STREAM_VALUE)
                && !accept.contains(MediaType.APPLICATION_JSON_VALUE);
        if (preferSse) {
            return builder.contentType(MediaType.TEXT_EVENT_STREAM)
                    .body("event: message\ndata: " + json + "\n\n");
        }
        return builder.contentType(MediaType.APPLICATION_JSON).body(json);
    }

    /**
     * GET /mcp：Streamable HTTP 规范允许服务端用 GET 建立 SSE 推送流。
     * 本服务没有服务端主动通知，按规范返回 405（客户端据此回退到普通 POST 请求/响应）。
     */
    @GetMapping("/mcp")
    public ResponseEntity<String> openStream(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        if (!authorized(token)) {
            return httpError(401, null, -32001, "未授权的 MCP 调用");
        }
        return ResponseEntity.status(405)
                .header(HttpHeaders.ALLOW, "POST, DELETE")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32000,"
                        + "\"message\":\"GET SSE 流未启用，请使用 POST /recruit/mcp 进行 Streamable HTTP 调用\"}}");
    }

    /** DELETE /mcp：客户端主动结束会话 */
    @DeleteMapping("/mcp")
    public ResponseEntity<Void> terminateSession(
            @RequestHeader(value = SESSION_HEADER, required = false) String sessionId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        if (!authorized(token)) {
            return ResponseEntity.status(401).build();
        }
        if (sessionId != null) {
            sessions.remove(sessionId);
            log.info("MCP 会话已终止 sessionId={}", sessionId);
        }
        return ResponseEntity.noContent().build();
    }

    // ==================== 私有辅助 ====================

    /** 配置了 auth-token 时才校验；未配置表示仅限本机匿名使用 */
    private boolean authorized(String token) {
        String expected = properties.getAuthToken();
        if (expected == null || expected.isBlank()) {
            return true;
        }
        return expected.equals(token);
    }

    private ResponseEntity<String> httpError(int status, JsonNode id, int code, String message) {
        String json;
        try {
            json = objectMapper.writeValueAsString(protocolService.error(id, code, message));
        } catch (Exception e) {
            json = "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":" + code
                    + ",\"message\":\"internal error\"}}";
        }
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(json);
    }
}
