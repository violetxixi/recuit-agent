package com.recruit.personaltool.support;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.BusinessException;
import com.recruit.personaltool.config.PersonalToolProperties;
import com.recruit.personaltool.entity.PersonalTool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 外部项目 HTTP API 工具处理器。
 * <p>
 * 配置结构（config_json）：
 * <pre>
 * {
 *   "method": "GET|POST|PUT|DELETE|PATCH|HEAD",
 *   "url": "https://api.example.com/users/{{args.id}}",
 *   "headers": {"X-Trace": "{{uuid}}"},
 *   "query": {"keyword": "{{args.keyword}}"},
 *   "bodyTemplate": "{\"name\": \"{{args.name}}\"}",
 *   "authType": "NONE|BEARER|API_KEY|BASIC|OAUTH2",
 *   "authHeader": "X-API-Key",
 *   "tokenUrl": "https://.../oauth/token",
 *   "clientId": "...",
 *   "responsePath": "$.data.items[0].name",
 *   "responseMode": "JSON|TEXT"
 * }
 * </pre>
 * 安全与稳定性：
 * <ul>
 *   <li>地址经过 {@link OutboundUrlGuard} 校验，禁止内网/回环（可配置放开）；</li>
 *   <li>禁止自动重定向，避免 302 绕过校验；</li>
 *   <li>响应体超过上限直接失败；非 2xx 统一转成可读错误；</li>
 *   <li>OAuth2 client_credentials 令牌在内存缓存，提前 60 秒过期。</li>
 * </ul>
 */
@Component
public class HttpApiToolHandler implements PersonalToolHandler {

    private static final Logger log = LoggerFactory.getLogger(HttpApiToolHandler.class);

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final long OAUTH_DEFAULT_EXPIRES_SECONDS = 3600L;
    private static final long ERROR_SNIPPET_CHARS = 300L;

    private final ObjectMapper objectMapper;
    private final TemplateRenderer renderer;
    private final OutboundUrlGuard urlGuard;
    private final PersonalToolProperties properties;
    private final HttpClient httpClient;
    /** OAuth2 令牌缓存：key = toolId|clientId|tokenUrl */
    private final Map<String, CachedToken> tokenCache = new ConcurrentHashMap<>();

    private record CachedToken(String token, long expireAt) {
    }

    public HttpApiToolHandler(ObjectMapper objectMapper,
                              TemplateRenderer renderer,
                              OutboundUrlGuard urlGuard,
                              PersonalToolProperties properties) {
        this.objectMapper = objectMapper;
        this.renderer = renderer;
        this.urlGuard = urlGuard;
        this.properties = properties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    @Override
    public String type() {
        return "HTTP";
    }

    @Override
    public Object execute(PersonalToolExecution execution) {
        PersonalTool tool = execution.getTool();
        Map<String, Object> config = ToolConfig.read(objectMapper, tool);
        Map<String, Object> variables = TemplateRenderer.variables(
                execution.getArgs(), execution.getUserId(), tool.getToolCode(), tool.getToolName());

        String method = ToolConfig.text(config, "method", "GET").toUpperCase(Locale.ROOT);
        String urlTemplate = ToolConfig.text(config, "url");
        if (urlTemplate == null) {
            throw new BusinessException("HTTP 工具未配置接口地址");
        }
        String url = appendQuery(renderer.render(urlTemplate, variables), config, variables);
        urlGuard.validate(url);

        long timeoutMs = resolveTimeout(tool);
        HttpRequest.Builder builder;
        try {
            builder = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Accept", "application/json, text/plain, */*");
        } catch (IllegalArgumentException e) {
            throw new BusinessException("接口地址格式非法：" + url);
        }

        applyHeaders(builder, config, variables);
        applyAuth(builder, execution, config);
        applyBody(builder, method, config, variables);

        HttpResponse<byte[]> response;
        try {
            response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException("接口调用被中断");
        } catch (Exception e) {
            throw new BusinessException("接口调用失败：" + safeMessage(e));
        }

        byte[] bytes = response.body() == null ? new byte[0] : response.body();
        if (bytes.length > properties.getMaxResponseBytes()) {
            throw new BusinessException("接口响应体过大（" + bytes.length + " 字节），已超过上限 "
                    + properties.getMaxResponseBytes() + " 字节");
        }
        String text = new String(bytes, StandardCharsets.UTF_8);
        int status = response.statusCode();
        if (status < 200 || status >= 300) {
            throw new BusinessException("接口返回 HTTP " + status + "："
                    + abbreviate(text, ERROR_SNIPPET_CHARS));
        }
        return parseResponse(text, config);
    }

    /** 解析响应：JSON 优先；配置了 responsePath 时只取目标字段；TEXT 模式返回原文 */
    private Object parseResponse(String text, Map<String, Object> config) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String mode = ToolConfig.text(config, "responseMode", "JSON").toUpperCase(Locale.ROOT);
        if ("TEXT".equals(mode)) {
            return text;
        }
        Object parsed;
        try {
            parsed = objectMapper.readValue(text, Object.class);
        } catch (Exception e) {
            // 声明 JSON 但实际不是 JSON（如 HTML 错误页）：返回原文，便于排查
            return text;
        }
        String path = ToolConfig.text(config, "responsePath");
        if (path == null) {
            return parsed;
        }
        Object extracted = JsonPathLite.extract(parsed, path);
        return extracted == null ? text : extracted;
    }

    /** 渲染并追加 query 参数 */
    private String appendQuery(String url, Map<String, Object> config, Map<String, Object> variables) {
        Map<String, Object> query = ToolConfig.map(config, "query");
        if (query.isEmpty()) {
            return url;
        }
        StringBuilder builder = new StringBuilder(url);
        builder.append(url.contains("?") ? '&' : '?');
        boolean first = true;
        for (Map.Entry<String, Object> entry : query.entrySet()) {
            String value = renderer.render(String.valueOf(entry.getValue()), variables);
            if (!first) {
                builder.append('&');
            }
            builder.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8))
                    .append('=')
                    .append(URLEncoder.encode(value, StandardCharsets.UTF_8));
            first = false;
        }
        return builder.toString();
    }

    /** 渲染自定义请求头；非法头名（如被 JDK 限制的 Host/Content-Length）转成可读错误 */
    private void applyHeaders(HttpRequest.Builder builder, Map<String, Object> config,
                              Map<String, Object> variables) {
        Map<String, Object> headers = ToolConfig.map(config, "headers");
        for (Map.Entry<String, Object> entry : headers.entrySet()) {
            String name = entry.getKey();
            if (name == null || name.isBlank() || entry.getValue() == null) {
                continue;
            }
            String value = renderer.render(String.valueOf(entry.getValue()), variables);
            try {
                builder.header(name.trim(), value);
            } catch (IllegalArgumentException e) {
                throw new BusinessException("请求头不合法：" + name);
            }
        }
    }

    /** 组装请求体：GET/HEAD 不带 body；其余按模板渲染，未显式设置 Content-Type 时默认 JSON */
    private void applyBody(HttpRequest.Builder builder, String method, Map<String, Object> config,
                           Map<String, Object> variables) {
        String bodyTemplate = ToolConfig.text(config, "bodyTemplate");
        boolean hasBody = bodyTemplate != null
                && !"GET".equals(method) && !"HEAD".equals(method);
        if (hasBody) {
            String body = renderer.render(bodyTemplate, variables);
            if (findHeader(config, "Content-Type") == null) {
                builder.header("Content-Type", "application/json;charset=UTF-8");
            }
            builder.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
    }

    /** 按鉴权方式添加请求头 */
    private void applyAuth(HttpRequest.Builder builder, PersonalToolExecution execution,
                           Map<String, Object> config) {
        String authType = ToolConfig.text(config, "authType", "NONE").toUpperCase(Locale.ROOT);
        String secret = execution.getSecret();
        switch (authType) {
            case "NONE":
                return;
            case "BEARER":
                requireSecret(secret, "Bearer Token");
                builder.header("Authorization", "Bearer " + secret);
                return;
            case "API_KEY":
                requireSecret(secret, "API Key");
                String header = ToolConfig.text(config, "authHeader", "X-API-Key");
                builder.header(header, secret);
                return;
            case "BASIC":
                String basicUser = ToolConfig.text(config, "clientId");
                if (basicUser == null) {
                    throw new BusinessException("Basic 鉴权缺少 clientId");
                }
                requireSecret(secret, "Basic 密码");
                builder.header("Authorization", basic(secret, basicUser));
                return;
            case "OAUTH2":
                builder.header("Authorization", "Bearer " + oauthToken(execution, config));
                return;
            default:
                throw new BusinessException("不支持的鉴权方式：" + authType);
        }
    }

    /** OAuth2 client_credentials：内存缓存 + 提前 60 秒过期，避免每次调用都换令牌 */
    private String oauthToken(PersonalToolExecution execution, Map<String, Object> config) {
        String tokenUrl = ToolConfig.text(config, "tokenUrl");
        String clientId = ToolConfig.text(config, "clientId");
        String secret = execution.getSecret();
        if (tokenUrl == null) {
            throw new BusinessException("OAuth2 鉴权缺少 tokenUrl");
        }
        if (clientId == null) {
            throw new BusinessException("OAuth2 鉴权缺少 clientId");
        }
        requireSecret(secret, "OAuth2 client_secret");
        String cacheKey = execution.getTool().getId() + "|" + clientId + "|" + tokenUrl;
        CachedToken cached = tokenCache.get(cacheKey);
        if (cached != null && cached.expireAt() > System.currentTimeMillis()) {
            return cached.token();
        }
        urlGuard.validate(tokenUrl);
        HttpRequest request = HttpRequest.newBuilder(URI.create(tokenUrl))
                .timeout(Duration.ofMillis(resolveTimeout(execution.getTool())))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Authorization", basic(secret, clientId))
                .POST(HttpRequest.BodyPublishers.ofString("grant_type=client_credentials",
                        StandardCharsets.UTF_8))
                .build();
        HttpResponse<byte[]> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException("获取 OAuth2 令牌被中断");
        } catch (Exception e) {
            throw new BusinessException("获取 OAuth2 令牌失败：" + safeMessage(e));
        }
        String text = response.body() == null ? "" : new String(response.body(), StandardCharsets.UTF_8);
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new BusinessException("获取 OAuth2 令牌失败：HTTP " + response.statusCode()
                    + "，" + abbreviate(text, ERROR_SNIPPET_CHARS));
        }
        Map<String, Object> body;
        try {
            body = objectMapper.readValue(text, new TypeReference<Map<String, Object>>() { });
        } catch (Exception e) {
            throw new BusinessException("OAuth2 令牌响应不是合法 JSON");
        }
        Object accessToken = body.get("access_token");
        if (accessToken == null || String.valueOf(accessToken).isBlank()) {
            throw new BusinessException("OAuth2 令牌响应缺少 access_token");
        }
        long expiresIn = OAUTH_DEFAULT_EXPIRES_SECONDS;
        if (body.get("expires_in") instanceof Number number) {
            expiresIn = number.longValue();
        }
        long ttlSeconds = Math.max(60L, expiresIn - 60L);
        tokenCache.put(cacheKey, new CachedToken(String.valueOf(accessToken),
                System.currentTimeMillis() + ttlSeconds * 1000L));
        return String.valueOf(accessToken);
    }

    /** 工具自身超时优先；统一收敛到 [1s, maxTimeoutMs] */
    private long resolveTimeout(PersonalTool tool) {
        int configured = tool.getTimeoutMs() == null
                ? properties.getDefaultTimeoutMs() : tool.getTimeoutMs();
        int clamped = Math.max(1000, Math.min(configured, properties.getMaxTimeoutMs()));
        return clamped;
    }

    private void requireSecret(String secret, String label) {
        if (secret == null || secret.isBlank()) {
            throw new BusinessException("未配置" + label);
        }
    }

    private String basic(String secret, String clientId) {
        String raw = clientId + ":" + (secret == null ? "" : secret);
        return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /** 在配置的 headers 中查找指定头（大小写不敏感） */
    private String findHeader(Map<String, Object> config, String name) {
        Map<String, Object> headers = ToolConfig.map(config, "headers");
        for (Map.Entry<String, Object> entry : headers.entrySet()) {
            if (name.equalsIgnoreCase(entry.getKey()) && entry.getValue() != null) {
                return String.valueOf(entry.getValue());
            }
        }
        return null;
    }

    private String abbreviate(String text, long max) {
        if (text == null) {
            return "";
        }
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() <= max ? flat : flat.substring(0, (int) max) + "...";
    }

    /** 异常信息脱敏：只保留类型与简短原因，避免把含密钥的完整堆栈写进对话 */
    private String safeMessage(Exception e) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) {
            return e.getClass().getSimpleName();
        }
        return abbreviate(message, 200);
    }
}
