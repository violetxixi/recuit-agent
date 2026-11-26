package com.recruit.infra.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.util.JsonUtil;
import com.recruit.domain.entity.McpServer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * MCP 客户端（Streamable HTTP + JSON-RPC 2.0）。
 * P1 只实现 Client 角色：initialize → tools/list / tools/call。
 */
@Slf4j
@Component
public class McpClient {

    private static final String PROTOCOL_VERSION = "2024-11-05";
    private static final String SESSION_HEADER = "Mcp-Session-Id";

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final ObjectMapper mapper = JsonUtil.mapper();
    private final AtomicLong ids = new AtomicLong();

    public Session initialize(McpServer server, String token) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("protocolVersion", PROTOCOL_VERSION);
        params.put("capabilities", Map.of());
        params.put("clientInfo", Map.of("name", "recruit-agent", "version", "0.2.0"));
        RpcResponse response = post(server, token, null, "initialize", params, true);
        if (response.error != null) {
            throw new IllegalStateException("MCP initialize 失败: " + response.error);
        }
        // 协议要求：initialize 后发送 initialized 通知；部分服务不返回响应，失败不影响后续调用
        try {
            post(server, token, response.sessionId, "notifications/initialized", null, false);
        } catch (Exception e) {
            log.debug("MCP initialized 通知失败（忽略）: {}", e.getMessage());
        }
        String version = response.result == null ? PROTOCOL_VERSION
                : String.valueOf(response.result.getOrDefault("protocolVersion", PROTOCOL_VERSION));
        return new Session(response.sessionId, version);
    }

    public List<McpToolDescriptor> listTools(McpServer server, String token) {
        Session session = initialize(server, token);
        RpcResponse response = post(server, token, session.sessionId(), "tools/list", Map.of(), true);
        if (response.error != null) {
            throw new IllegalStateException("MCP tools/list 失败: " + response.error);
        }
        List<McpToolDescriptor> result = new ArrayList<>();
        Object tools = response.result == null ? null : response.result.get("tools");
        if (tools instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> tool) {
                    String name = str(tool.get("name"));
                    if (!StringUtils.hasText(name)) {
                        continue;
                    }
                    result.add(new McpToolDescriptor(name, str(tool.get("description")),
                            JsonUtil.safeJson(tool.get("inputSchema"))));
                }
            }
        }
        return result;
    }

    public McpCallResult callTool(McpServer server, String token, String toolName,
                                  Map<String, Object> arguments) {
        long start = System.currentTimeMillis();
        Session session = initialize(server, token);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("name", toolName);
        params.put("arguments", arguments == null ? Map.of() : arguments);
        RpcResponse response = post(server, token, session.sessionId(), "tools/call", params, true);
        long elapsed = System.currentTimeMillis() - start;
        if (response.error != null) {
            return new McpCallResult(null, true, elapsed, response.error);
        }
        Map<String, Object> result = response.result == null ? Map.of() : response.result;
        boolean error = Boolean.TRUE.equals(result.get("isError"));
        Object content = result.get("content");
        return new McpCallResult(content == null ? result : content, error, elapsed, null);
    }

    private RpcResponse post(McpServer server, String token, String sessionId, String method,
                             Object params, boolean expectResult) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("jsonrpc", "2.0");
        boolean notification = method.startsWith("notifications/");
        if (!notification) {
            payload.put("id", ids.incrementAndGet());
        }
        payload.put("method", method);
        if (params != null) {
            payload.put("params", params);
        }
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(server.getEndpoint()))
                    .timeout(Duration.ofMillis(server.getTimeoutMs() == null ? 30000 : server.getTimeoutMs()))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json, text/event-stream")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(payload)));
            if (StringUtils.hasText(sessionId)) {
                builder.header(SESSION_HEADER, sessionId);
            }
            if ("BEARER".equalsIgnoreCase(server.getAuthType()) && StringUtils.hasText(token)) {
                builder.header("Authorization", "Bearer " + token);
            }
            HttpResponse<String> response = http.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString());
            String newSession = response.headers().firstValue(SESSION_HEADER).orElse(sessionId);
            if (response.statusCode() >= 400) {
                throw new IllegalStateException("MCP HTTP " + response.statusCode() + ": " + response.body());
            }
            String body = response.body();
            if (!StringUtils.hasText(body)) {
                return new RpcResponse(null, newSession, null);
            }
            JsonNode node = parseBody(body, response.headers().firstValue("Content-Type").orElse(""));
            if (node == null) {
                return new RpcResponse(null, newSession, null);
            }
            if (node.hasNonNull("error")) {
                JsonNode error = node.get("error");
                return new RpcResponse(null, newSession,
                        str(error.path("message").asText(error.toString())));
            }
            Map<String, Object> result = node.has("result")
                    ? mapper.convertValue(node.get("result"), Map.class) : null;
            return new RpcResponse(result, newSession, null);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            log.warn("MCP 调用失败 {}: {}", method, e.getMessage());
            throw new IllegalStateException("MCP 调用失败: " + e.getMessage(), e);
        }
    }

    /**
     * 兼容 SSE 响应：取最后一条 data 行。
     */
    private JsonNode parseBody(String body, String contentType) throws Exception {
        if (contentType != null && contentType.contains("text/event-stream")) {
            JsonNode last = null;
            for (String line : body.split("\\r?\\n")) {
                if (line.startsWith("data:")) {
                    String data = line.substring(5).trim();
                    if (!data.isEmpty()) {
                        last = mapper.readTree(data);
                    }
                }
            }
            return last;
        }
        return mapper.readTree(body);
    }

    private String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    public record Session(String sessionId, String protocolVersion) {
    }

    public record McpToolDescriptor(String name, String description, String inputSchema) {
    }

    public record McpCallResult(Object result, boolean error, long elapsedMs, String errorMessage) {
    }

    private record RpcResponse(Map<String, Object> result, String sessionId, String error) {
    }
}
