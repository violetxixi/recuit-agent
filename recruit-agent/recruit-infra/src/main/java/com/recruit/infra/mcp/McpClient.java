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

    /**
     * 发现资源（resources/list）。部分 Server 不支持资源能力，由调用方按需忽略异常。
     */
    public List<McpAssetDescriptor> listResources(McpServer server, String token) {
        Session session = initialize(server, token);
        RpcResponse response = post(server, token, session.sessionId(), "resources/list", Map.of(), true);
        if (response.error != null) {
            throw new IllegalStateException("MCP resources/list 失败: " + response.error);
        }
        List<McpAssetDescriptor> result = new ArrayList<>();
        Object resources = response.result == null ? null : response.result.get("resources");
        if (resources instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> resource) {
                    String uri = str(resource.get("uri"));
                    String name = str(resource.get("name"));
                    if (!StringUtils.hasText(uri) && !StringUtils.hasText(name)) {
                        continue;
                    }
                    result.add(new McpAssetDescriptor("RESOURCE",
                            StringUtils.hasText(name) ? name : uri, uri,
                            str(resource.get("description")), "{}"));
                }
            }
        }
        return result;
    }

    /**
     * 发现提示词（prompts/list）。
     */
    public List<McpAssetDescriptor> listPrompts(McpServer server, String token) {
        Session session = initialize(server, token);
        RpcResponse response = post(server, token, session.sessionId(), "prompts/list", Map.of(), true);
        if (response.error != null) {
            throw new IllegalStateException("MCP prompts/list 失败: " + response.error);
        }
        List<McpAssetDescriptor> result = new ArrayList<>();
        Object prompts = response.result == null ? null : response.result.get("prompts");
        if (prompts instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> prompt) {
                    String name = str(prompt.get("name"));
                    if (!StringUtils.hasText(name)) {
                        continue;
                    }
                    result.add(new McpAssetDescriptor("PROMPT", name, null,
                            str(prompt.get("description")),
                            JsonUtil.safeJson(prompt.get("arguments"))));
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
        if ("SSE".equalsIgnoreCase(server.getTransport())) {
            return postLegacySse(server, token, payload, expectResult);
        }
        return postStreamableHttp(server, token, sessionId, payload);
    }

    /**
     * 新版 Streamable HTTP：请求与响应同一 POST 通道，响应可能是 JSON 或 SSE。
     */
    private RpcResponse postStreamableHttp(McpServer server, String token, String sessionId,
                                           Map<String, Object> payload) {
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
            return toRpcResponse(node, newSession);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            log.warn("MCP 调用失败 {}: {}", payload.get("method"), e.getMessage());
            throw new IllegalStateException("MCP 调用失败: " + e.getMessage(), e);
        }
    }

    /**
     * 兼容旧版 HTTP+SSE 传输：GET 建立事件流，读取 endpoint 事件获得消息投递地址，
     * 再 POST JSON-RPC 请求，并从同一条事件流中读取对应 id 的响应。
     */
    private RpcResponse postLegacySse(McpServer server, String token, Map<String, Object> payload,
                                      boolean expectResult) {
        long timeout = server.getTimeoutMs() == null ? 30000 : server.getTimeoutMs();
        long deadline = System.currentTimeMillis() + timeout;
        HttpResponse<java.io.InputStream> response = null;
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(server.getEndpoint()))
                    .timeout(Duration.ofMillis(timeout))
                    .header("Accept", "text/event-stream")
                    .GET();
            if ("BEARER".equalsIgnoreCase(server.getAuthType()) && StringUtils.hasText(token)) {
                builder.header("Authorization", "Bearer " + token);
            }
            response = http.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() >= 400) {
                throw new IllegalStateException("MCP SSE HTTP " + response.statusCode());
            }
            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(response.body(), java.nio.charset.StandardCharsets.UTF_8));
            String messageUrl = readEndpointEvent(reader, server.getEndpoint(), deadline);
            if (messageUrl == null) {
                throw new IllegalStateException("MCP SSE 未返回 endpoint 事件");
            }
            HttpRequest.Builder post = HttpRequest.newBuilder()
                    .uri(URI.create(messageUrl))
                    .timeout(Duration.ofMillis(timeout))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(payload)));
            if ("BEARER".equalsIgnoreCase(server.getAuthType()) && StringUtils.hasText(token)) {
                post.header("Authorization", "Bearer " + token);
            }
            HttpResponse<String> posted = http.send(post.build(),
                    HttpResponse.BodyHandlers.ofString());
            if (posted.statusCode() >= 400) {
                throw new IllegalStateException("MCP SSE 投递失败 HTTP " + posted.statusCode());
            }
            if (!expectResult || !payload.containsKey("id")) {
                return new RpcResponse(null, null, null);
            }
            long expectedId = ((Number) payload.get("id")).longValue();
            String event = "message";
            StringBuilder data = new StringBuilder();
            while (System.currentTimeMillis() < deadline) {
                String line = reader.readLine();
                if (line == null) {
                    break;
                }
                if (line.isEmpty()) {
                    JsonNode node = parseEventData(event, data.toString());
                    event = "message";
                    data.setLength(0);
                    if (node == null) {
                        continue;
                    }
                    if (node.has("id") && node.get("id").asLong() == expectedId) {
                        return toRpcResponse(node, null);
                    }
                    continue;
                }
                if (line.startsWith("event:")) {
                    event = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    data.append(line.substring(5).trim());
                }
            }
            throw new IllegalStateException("MCP SSE 响应超时");
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            log.warn("MCP SSE 调用失败 {}: {}", payload.get("method"), e.getMessage());
            throw new IllegalStateException("MCP SSE 调用失败: " + e.getMessage(), e);
        } finally {
            if (response != null && response.body() != null) {
                try {
                    response.body().close();
                } catch (Exception ignored) {
                    // 忽略关闭异常
                }
            }
        }
    }

    private String readEndpointEvent(java.io.BufferedReader reader, String endpoint, long deadline)
            throws Exception {
        String event = "message";
        StringBuilder data = new StringBuilder();
        while (System.currentTimeMillis() < deadline) {
            String line = reader.readLine();
            if (line == null) {
                return null;
            }
            if (line.isEmpty()) {
                if ("endpoint".equals(event) && data.length() > 0) {
                    String target = data.toString().trim();
                    URI base = URI.create(endpoint);
                    return (target.startsWith("http://") || target.startsWith("https://"))
                            ? target : base.resolve(target).toString();
                }
                event = "message";
                data.setLength(0);
                continue;
            }
            if (line.startsWith("event:")) {
                event = line.substring(6).trim();
            } else if (line.startsWith("data:")) {
                data.append(line.substring(5).trim());
            }
        }
        return null;
    }

    private JsonNode parseEventData(String event, String data) {
        if (!StringUtils.hasText(data) || !"message".equals(event)) {
            return null;
        }
        try {
            return mapper.readTree(data);
        } catch (Exception e) {
            return null;
        }
    }

    private RpcResponse toRpcResponse(JsonNode node, String sessionId) {
        if (node == null) {
            return new RpcResponse(null, sessionId, null);
        }
        if (node.hasNonNull("error")) {
            JsonNode error = node.get("error");
            return new RpcResponse(null, sessionId,
                    str(error.path("message").asText(error.toString())));
        }
        Map<String, Object> result = node.has("result")
                ? mapper.convertValue(node.get("result"), Map.class) : null;
        return new RpcResponse(result, sessionId, null);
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

    /**
     * MCP 资源/提示词描述。assetType 取值 RESOURCE / PROMPT。
     */
    public record McpAssetDescriptor(String assetType, String name, String uri,
                                     String description, String schemaJson) {
    }

    public record McpCallResult(Object result, boolean error, long elapsedMs, String errorMessage) {
    }

    private record RpcResponse(Map<String, Object> result, String sessionId, String error) {
    }
}
