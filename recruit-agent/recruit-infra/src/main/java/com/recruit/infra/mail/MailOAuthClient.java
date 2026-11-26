package com.recruit.infra.mail;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.util.JsonUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 邮箱 OAuth2 授权码客户端（Google / Microsoft 365 通用）。
 * 未配置 client-id/secret 时视为未启用，业务层会提示改用 IMAP 授权码。
 */
@Slf4j
@Component
public class MailOAuthClient {

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .build();
    private final ObjectMapper mapper = JsonUtil.mapper();

    @Value("${recruit.mail.oauth.enabled:false}")
    private boolean enabled;

    @Value("${recruit.mail.oauth.provider:GOOGLE}")
    private String provider;

    @Value("${recruit.mail.oauth.client-id:}")
    private String clientId;

    @Value("${recruit.mail.oauth.client-secret:}")
    private String clientSecret;

    @Value("${recruit.mail.oauth.redirect-uri:http://localhost:8080/recruit/mail/oauth/callback}")
    private String redirectUri;

    @Value("${recruit.mail.oauth.authorize-uri:https://accounts.google.com/o/oauth2/v2/auth}")
    private String authorizeUri;

    @Value("${recruit.mail.oauth.token-uri:https://oauth2.googleapis.com/token}")
    private String tokenUri;

    @Value("${recruit.mail.oauth.scope:https://mail.google.com/ openid email}")
    private String scope;

    public boolean enabled() {
        return enabled && StringUtils.hasText(clientId) && StringUtils.hasText(clientSecret);
    }

    public String provider() {
        return provider;
    }

    public String authorizationUrl(String state) {
        requireEnabled();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("response_type", "code");
        params.put("client_id", clientId);
        params.put("redirect_uri", redirectUri);
        params.put("scope", scope);
        params.put("state", state);
        params.put("access_type", "offline");
        params.put("prompt", "consent");
        String query = params.entrySet().stream()
                .map(e -> encode(e.getKey()) + "=" + encode(e.getValue()))
                .collect(Collectors.joining("&"));
        return authorizeUri + (authorizeUri.contains("?") ? "&" : "?") + query;
    }

    public TokenResult exchange(String code) {
        requireEnabled();
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "authorization_code");
        form.put("code", code);
        form.put("redirect_uri", redirectUri);
        form.put("client_id", clientId);
        form.put("client_secret", clientSecret);
        return postForm(form);
    }

    public TokenResult refresh(String refreshToken) {
        requireEnabled();
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "refresh_token");
        form.put("refresh_token", refreshToken);
        form.put("client_id", clientId);
        form.put("client_secret", clientSecret);
        return postForm(form);
    }

    private TokenResult postForm(Map<String, String> form) {
        String body = form.entrySet().stream()
                .map(e -> encode(e.getKey()) + "=" + encode(e.getValue()))
                .collect(Collectors.joining("&"));
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(tokenUri))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                throw new IllegalStateException("OAuth2 换取令牌失败: " + response.body());
            }
            JsonNode node = mapper.readTree(response.body());
            String accessToken = node.path("access_token").asText(null);
            if (!StringUtils.hasText(accessToken)) {
                throw new IllegalStateException("OAuth2 响应缺少 access_token");
            }
            String refreshToken = node.path("refresh_token").asText(null);
            long expiresIn = node.path("expires_in").asLong(3600);
            String idToken = node.path("id_token").asText(null);
            return new TokenResult(accessToken, refreshToken, expiresIn, extractEmail(idToken));
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            log.warn("OAuth2 请求失败: {}", e.getMessage());
            throw new IllegalStateException("OAuth2 请求失败: " + e.getMessage(), e);
        }
    }

    /**
     * P1 仅解析 id_token 载荷读取邮箱，不做签名验签（令牌来自受信 token 端点）。
     */
    private String extractEmail(String idToken) {
        if (!StringUtils.hasText(idToken)) {
            return null;
        }
        String[] parts = idToken.split("\\.");
        if (parts.length < 2) {
            return null;
        }
        try {
            byte[] payload = Base64.getUrlDecoder().decode(parts[1]);
            JsonNode node = mapper.readTree(payload);
            String email = node.path("email").asText(null);
            if (!StringUtils.hasText(email)) {
                email = node.path("preferred_username").asText(null);
            }
            return email;
        } catch (Exception e) {
            log.warn("解析 id_token 失败: {}", e.getMessage());
            return null;
        }
    }

    private void requireEnabled() {
        if (!enabled()) {
            throw new IllegalStateException("OAuth2 邮箱授权未启用，请在配置中填写 client-id/client-secret 或改用 IMAP 授权码");
        }
    }

    private String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    public record TokenResult(String accessToken, String refreshToken, long expiresIn, String email) {
    }
}
