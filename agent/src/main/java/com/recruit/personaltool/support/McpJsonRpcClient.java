package com.recruit.personaltool.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.BusinessException;
import com.recruit.personaltool.config.PersonalToolProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * MCP Streamable HTTP 客户端（自实现 JSON-RPC 2.0，无第三方依赖）。
 * <p>
 * 支持的流程：
 * <ol>
 *   <li>{@code initialize}：协商协议版本，记录 Mcp-Session-Id；</li>
 *   <li>{@code notifications/initialized}：初始化完成通知（失败不影响后续调用）；</li>
 *   <li>{@code tools/list}：自动分页拉取全部工具；</li>
 *   <li>{@code tools/call}：调用远端工具并解析 content 内容。</li>
 * </ol>
 * 兼容性：响应既支持普通 {@code application/json}，也支持
 * {@code text/event-stream}（SSE，逐事件解析 data 行）。
 * 会话失效（HTTP 404 / 会话相关 400）时自动重新 initialize 并重试一次。
 */
@Component
public class McpJsonRpcClient {

    private static final Logger log = LoggerFactory.getLogger(McpJsonRpcClient.class);

    /** 客户端支持的最新协议版本，与仓库内 MCP 服务端保持一致 */
    private static final String PROTOCOL_VERSION = "2025-06-18";
    private static final String CLIENT_NAME = "recruit-agent";
    private static final String CLIENT_VERSION = "1.0.0";
    /** 会话空闲过期时间：超过后重新 initialize */
    private static final long SESSION_TTL_MS = 10 * 60 * 1000L;
    /** tools/list 分页上限，防止远端异常游标导致死循环 */
    private static final int MAX_PAGES = 20;

    private final ObjectMapper objectMapper;
    private final PersonalToolProperties properties;
    private final OutboundUrlGuard urlGuard;
    private final HttpClient httpClient;
    private final Map<Long, Session> sessions = new ConcurrentHashMap<>();
    private final AtomicInteger requestIds = new AtomicInteger(1);

    /** 会话信息：sessionId 可能为空（服务端不强制会话时） */
    private record Session(String sessionId, String protocolVersion, long createdAt) {
    }

    /** HTTP 原始响应 */
    private record HttpResult(int status, String contentType, String sessionId, String body) {
    }

    /** 会话失效，需要重新初始化 */
    private static class SessionExpiredException extends RuntimeException {
    }

    public McpJsonRpcClient(ObjectMapper objectMapper,
                            PersonalToolProperties properties,
                            OutboundUrlGuard urlGuard) {
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.urlGuard = urlGuard;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    /**
     * 初始化连接（测试连通性也调用此方法）。
     *
     * @return 远端服务器信息
     */
    public McpServerInfo initialize(McpServerConnection connection) {
        urlGuard.validate(connection.endpointUrl());
        int id = requestIds.getAndIncrement();
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("protocolVersion", PROTOCOL_VERSION);
        params.put("capabilities", Map.of());
        params.put("clientInfo", Map.of("name", CLIENT_NAME, "version", CLIENT_VERSION));

        HttpResult result = post(connection, rpc(id, "initialize", params), null, timeoutMs());
        Map<String, Object> response = parseRpc(result, id);
        Map<String, Object> resultMap = asMap(response.get("result"));
        Map<String, Object> serverInfo = asMap(resultMap.get("serverInfo"));
        String protocol = text(resultMap.get("protocolVersion"), PROTOCOL_VERSION);
        String sessionId = result.sessionId();
        if (sessionId != null && !sessionId.isBlank()) {
            sessions.put(connection.serverId(), new Session(sessionId, protocol, System.currentTimeMillis()));
        } else {
            sessions.remove(connection.serverId());
        }
        // 初始化完成通知：规范要求发送，失败不阻塞（部分服务端不强制）
        try {
            Map<String, Object> notification = rpc(null, "notifications/initialized", Map.of());
            post(connection, notification, sessionId, timeoutMs());
        } catch (RuntimeException e) {
            log.debug("MCP initialized 通知发送失败 serverId={}: {}", connection.serverId(), e.getMessage());
        }
        return new McpServerInfo(text(serverInfo.get("name"), ""),
                text(serverInfo.get("version"), ""), protocol);
    }

    /** 拉取远端全部工具（自动分页） */
    public List<McpToolDefinition> listTools(McpServerConnection connection) {
        ensureSession(connection);
        List<McpToolDefinition> tools = new ArrayList<>();
        String cursor = null;
        for (int page = 0; page < MAX_PAGES; page++) {
            Map<String, Object> params = new LinkedHashMap<>();
            if (cursor != null) {
                params.put("cursor", cursor);
            }
            Map<String, Object> result = call(connection, "tools/list", params, timeoutMs());
            Object listNode = result.get("tools");
            if (listNode instanceof List<?> list) {
                for (Object item : list) {
                    Map<String, Object> tool = asMap(item);
                    String name = text(tool.get("name"), null);
                    if (name == null) {
                        continue;
                    }
                    String description = text(tool.get("description"), "");
                    String inputSchema = "";
                    Object schema = tool.get("inputSchema");
                    if (schema != null) {
                        try {
                            inputSchema = objectMapper.writeValueAsString(schema);
                        } catch (Exception e) {
                            inputSchema = "";
                        }
                    }
                    tools.add(new McpToolDefinition(name, description, inputSchema));
                }
            }
            String next = text(result.get("nextCursor"), null);
            if (next == null || next.isBlank()) {
                break;
            }
            cursor = next;
        }
        return tools;
    }

    /**
     * 调用远端工具。
     *
     * @return 归一化结果：单个 text content 且可解析为 JSON 时返回解析后的对象，否则返回原始 result
     */
    public Object callTool(McpServerConnection connection, String toolName,
                           Map<String, Object> arguments, int timeoutMs) {
        ensureSession(connection);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("name", toolName);
        params.put("arguments", arguments == null ? Map.of() : arguments);
        Map<String, Object> result = call(connection, "tools/call", params, timeoutMs);
        Object content = result.get("content");
        String textContent = extractText(content);
        if (Boolean.TRUE.equals(result.get("isError"))) {
            throw new BusinessException("MCP 工具执行失败："
                    + (textContent == null || textContent.isBlank() ? "远端返回 isError=true" : textContent));
        }
        if (content instanceof List<?> list && list.size() == 1 && textContent != null) {
            try {
                return objectMapper.readValue(textContent, Object.class);
            } catch (Exception e) {
                return textContent;
            }
        }
        return result;
    }

    /** 使某个服务器的会话失效（配置变更或删除时调用） */
    public void invalidate(Long serverId) {
        if (serverId != null) {
            sessions.remove(serverId);
        }
    }

    // ==================== 内部实现 ====================

    /** 保证有可用会话：不存在或超过 TTL 时重新 initialize */
    private void ensureSession(McpServerConnection connection) {
        Session session = sessions.get(connection.serverId());
        if (session == null || System.currentTimeMillis() - session.createdAt() > SESSION_TTL_MS) {
            initialize(connection);
        }
    }

    /** 发送 JSON-RPC 请求；会话失效时自动重连并重试一次 */
    private Map<String, Object> call(McpServerConnection connection, String method,
                                     Map<String, Object> params, int timeoutMs) {
        try {
            return callOnce(connection, method, params, timeoutMs);
        } catch (SessionExpiredException e) {
            log.info("MCP 会话失效，重新初始化后重试 serverId={}", connection.serverId());
            sessions.remove(connection.serverId());
            initialize(connection);
            return callOnce(connection, method, params, timeoutMs);
        }
    }

    private Map<String, Object> callOnce(McpServerConnection connection, String method,
                                         Map<String, Object> params, int timeoutMs) {
        Session session = sessions.get(connection.serverId());
        int id = requestIds.getAndIncrement();
        HttpResult result = post(connection, rpc(id, method, params),
                session == null ? null : session.sessionId(), timeoutMs);
        Map<String, Object> response = parseRpc(result, id);
        return asMap(response.get("result"));
    }

    /** 构造 JSON-RPC 报文；id 为 null 表示通知（无响应体） */
    private Map<String, Object> rpc(Integer id, String method, Map<String, Object> params) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jsonrpc", "2.0");
        if (id != null) {
            body.put("id", id);
        }
        body.put("method", method);
        if (params != null) {
            body.put("params", params);
        }
        return body;
    }

    /** 发送 POST 请求（统一 JSON + SSE 接受头、会话头、鉴权头） */
    private HttpResult post(McpServerConnection connection, Map<String, Object> body,
                            String sessionId, int timeoutMs) {
        String json;
        try {
            json = objectMapper.writeValueAsString(body);
        } catch (Exception e) {
            throw new BusinessException("MCP 请求序列化失败：" + e.getMessage());
        }
        HttpRequest.Builder builder;
        try {
            builder = HttpRequest.newBuilder(URI.create(connection.endpointUrl()))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json, text/event-stream")
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            throw new BusinessException("MCP 端点地址非法：" + connection.endpointUrl());
        }
        if (sessionId != null && !sessionId.isBlank()) {
            builder.header("Mcp-Session-Id", sessionId);
            Session session = sessions.get(connection.serverId());
            if (session != null && session.protocolVersion() != null) {
                builder.header("MCP-Protocol-Version", session.protocolVersion());
            }
        }
        applyAuth(builder, connection);
        HttpResponse<byte[]> response;
        try {
            response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException("MCP 调用被中断");
        } catch (Exception e) {
            throw new BusinessException("MCP 连接失败：" + e.getMessage());
        }
        byte[] bytes = response.body() == null ? new byte[0] : response.body();
        if (bytes.length > properties.getMaxResponseBytes()) {
            throw new BusinessException("MCP 响应体过大（" + bytes.length + " 字节）");
        }
        String contentType = response.headers().firstValue("Content-Type").orElse("");
        String newSessionId = response.headers().firstValue("Mcp-Session-Id").orElse(null);
        return new HttpResult(response.statusCode(), contentType, newSessionId,
                new String(bytes, StandardCharsets.UTF_8));
    }

    /** 鉴权：BEARER / API_KEY（不支持 OAuth2，MCP 规范推荐标准 Authorization 头） */
    private void applyAuth(HttpRequest.Builder builder, McpServerConnection connection) {
        String authType = connection.authType() == null ? "NONE" : connection.authType().toUpperCase(Locale.ROOT);
        String secret = connection.secret();
        switch (authType) {
            case "BEARER":
                if (secret == null || secret.isBlank()) {
                    throw new BusinessException("MCP 服务器未配置 Bearer Token");
                }
                builder.header("Authorization", "Bearer " + secret);
                return;
            case "API_KEY":
                if (secret == null || secret.isBlank()) {
                    throw new BusinessException("MCP 服务器未配置 API Key");
                }
                String header = connection.authHeader() == null || connection.authHeader().isBlank()
                        ? "X-API-Key" : connection.authHeader();
                builder.header(header, secret);
                return;
            case "NONE":
            default:
                return;
        }
    }

    /** 解析 JSON-RPC 响应；HTTP 异常 / JSON-RPC error 统一转业务异常 */
    private Map<String, Object> parseRpc(HttpResult result, int id) {
        if (result.status() == 404 || (result.status() == 400 && result.body() != null
                && result.body().toLowerCase(Locale.ROOT).contains("session"))) {
            throw new SessionExpiredException();
        }
        if (result.status() < 200 || result.status() >= 300) {
            throw new BusinessException("MCP 服务返回 HTTP " + result.status() + "："
                    + abbreviate(result.body()));
        }
        if (result.body() == null || result.body().isBlank()) {
            throw new BusinessException("MCP 服务返回空响应");
        }
        Object payload = parsePayload(result, id);
        Map<String, Object> message = asMap(payload);
        if (message.isEmpty()) {
            throw new BusinessException("MCP 响应不是合法 JSON-RPC 报文");
        }
        Object error = message.get("error");
        if (error != null) {
            Map<String, Object> errorMap = asMap(error);
            String messageText = text(errorMap.get("message"), "未知错误");
            throw new BusinessException("MCP 调用失败：" + messageText);
        }
        if (!message.containsKey("result")) {
            throw new BusinessException("MCP 响应缺少 result 字段");
        }
        return message;
    }

    /** 解析响应体：优先按 content-type 判断 SSE，SSE 中取 id 匹配的事件 */
    private Object parsePayload(HttpResult result, int id) {
        String contentType = result.contentType() == null
                ? "" : result.contentType().toLowerCase(Locale.ROOT);
        try {
            if (contentType.contains("text/event-stream")) {
                List<Object> messages = new ArrayList<>();
                StringBuilder data = new StringBuilder();
                for (String line : result.body().split("\\R")) {
                    if (line.isEmpty()) {
                        flushSse(data, messages);
                        data.setLength(0);
                    } else if (line.startsWith("data:")) {
                        data.append(line.substring(5).trim());
                    }
                }
                flushSse(data, messages);
                for (Object message : messages) {
                    Map<String, Object> map = asMap(message);
                    if (map.get("id") != null && String.valueOf(map.get("id")).equals(String.valueOf(id))) {
                        return message;
                    }
                }
                return messages.isEmpty() ? null : messages.get(messages.size() - 1);
            }
            return objectMapper.readValue(result.body(), Object.class);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("MCP 响应解析失败：" + e.getMessage());
        }
    }

    /** 把累积的 SSE data 解析为 JSON 并加入列表；非 JSON 事件忽略 */
    private void flushSse(StringBuilder data, List<Object> messages) {
        if (data.length() == 0) {
            return;
        }
        try {
            messages.add(objectMapper.readValue(data.toString(), Object.class));
        } catch (Exception ignore) {
            // keep-alive 等非 JSON 事件直接忽略
        }
        data.setLength(0);
    }

    /** 从 tools/call 的 content 数组中提取文本 */
    private String extractText(Object content) {
        if (!(content instanceof List<?> list)) {
            return null;
        }
        StringBuilder builder = new StringBuilder();
        for (Object item : list) {
            Map<String, Object> map = asMap(item);
            if ("text".equals(text(map.get("type"), "")) && map.get("text") != null) {
                if (builder.length() > 0) {
                    builder.append('\n');
                }
                builder.append(map.get("text"));
            }
        }
        return builder.length() == 0 ? null : builder.toString();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                result.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            return result;
        }
        return new LinkedHashMap<>();
    }

    private String text(Object value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String text = String.valueOf(value);
        return text.isBlank() ? fallback : text;
    }

    private int timeoutMs() {
        return Math.max(1000, properties.getDefaultTimeoutMs());
    }

    private String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() <= 300 ? flat : flat.substring(0, 300) + "...";
    }
}
