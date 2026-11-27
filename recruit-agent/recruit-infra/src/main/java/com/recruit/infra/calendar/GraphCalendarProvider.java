package com.recruit.infra.calendar;

import com.fasterxml.jackson.databind.JsonNode;
import com.recruit.common.util.JsonUtil;
import com.recruit.domain.entity.Invitation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Microsoft Graph（M365 / Outlook）日历同步。
 * 配置：recruit.calendar.mode=graph + recruit.calendar.graph.*（应用凭证 + 目标用户）。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "recruit.calendar.mode", havingValue = "graph")
public class GraphCalendarProvider implements CalendarProvider {

    private static final DateTimeFormatter GRAPH_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final String DEFAULT_GRAPH = "https://graph.microsoft.com/v1.0";

    @Value("${recruit.calendar.graph.tenant-id:}")
    private String tenantId;

    @Value("${recruit.calendar.graph.client-id:}")
    private String clientId;

    @Value("${recruit.calendar.graph.client-secret:}")
    private String clientSecret;

    @Value("${recruit.calendar.graph.user-id:}")
    private String userId;

    @Value("${recruit.calendar.graph.base-url:https://graph.microsoft.com/v1.0}")
    private String baseUrl;

    @Value("${recruit.calendar.graph.timeout-ms:10000}")
    private long timeoutMs;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private volatile String accessToken;
    private volatile long tokenExpireAt;

    @Override
    public String providerName() {
        return "GRAPH";
    }

    @Override
    public boolean available() {
        return StringUtils.hasText(tenantId) && StringUtils.hasText(clientId)
                && StringUtils.hasText(clientSecret) && StringUtils.hasText(userId);
    }

    @Override
    public String publish(Invitation invitation, String icsContent) {
        if (!available()) {
            return null;
        }
        if (invitation.getInterviewTime() == null) {
            throw new IllegalStateException("面试时间为空，无法创建 Graph 日历事件");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("subject", StringUtils.hasText(invitation.getSubject())
                ? invitation.getSubject() : "面试邀约");
        body.put("body", Map.of("contentType", "HTML",
                "content", invitation.getBodySnapshot() == null ? "" : invitation.getBodySnapshot()));
        body.put("start", Map.of("dateTime",
                invitation.getInterviewTime().format(GRAPH_TIME), "timeZone", "Asia/Shanghai"));
        body.put("end", Map.of("dateTime",
                invitation.getInterviewTime().plusHours(1).format(GRAPH_TIME), "timeZone", "Asia/Shanghai"));
        if (StringUtils.hasText(invitation.getLocation())) {
            body.put("location", Map.of("displayName", invitation.getLocation()));
        }
        body.put("attendees", List.of(Map.of(
                "emailAddress", Map.of("address", invitation.getToEmail()),
                "type", "required")));
        body.put("transactionId", "recruit-invitation-" + invitation.getId());
        HttpResponse<String> response = send("POST", eventsUrl(), body);
        JsonNode node = read(response);
        if (node == null || !node.hasNonNull("id")) {
            throw new IllegalStateException("Graph 创建日历事件失败: " + response.body());
        }
        return node.get("id").asText();
    }

    @Override
    public void cancel(String eventId) {
        if (!available() || !StringUtils.hasText(eventId)) {
            return;
        }
        try {
            send("DELETE", eventsUrl() + "/" + URLEncoder.encode(eventId, StandardCharsets.UTF_8), null);
        } catch (Exception e) {
            log.warn("Graph 取消日历事件失败 {}: {}", eventId, e.getMessage());
        }
    }

    @Override
    public CalendarEventState fetch(String eventId) {
        if (!available() || !StringUtils.hasText(eventId)) {
            return null;
        }
        try {
            HttpResponse<String> response = send("GET", eventsUrl() + "/"
                    + URLEncoder.encode(eventId, StandardCharsets.UTF_8)
                    + "?$select=isCancelled,attendees", null);
            JsonNode node = read(response);
            if (node == null) {
                return null;
            }
            boolean cancelled = node.path("isCancelled").asBoolean(false);
            String attendeeStatus = null;
            JsonNode attendees = node.path("attendees");
            if (attendees.isArray() && !attendees.isEmpty()) {
                attendeeStatus = attendees.get(0).path("status").path("response").asText(null);
            }
            return new CalendarEventState(cancelled ? "CANCELLED" : "CONFIRMED",
                    attendeeStatus, cancelled ? "cancelled" : "confirmed");
        } catch (Exception e) {
            log.warn("Graph 拉取日历事件状态失败 {}: {}", eventId, e.getMessage());
            return null;
        }
    }

    private String eventsUrl() {
        return baseUrl + "/users/" + URLEncoder.encode(userId, StandardCharsets.UTF_8) + "/events";
    }

    private HttpResponse<String> send(String method, String url, Object body) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Authorization", "Bearer " + token())
                    .header("Content-Type", "application/json");
            if ("GET".equals(method)) {
                builder.GET();
            } else if ("DELETE".equals(method)) {
                builder.DELETE();
            } else {
                builder.method(method, HttpRequest.BodyPublishers.ofString(
                        JsonUtil.safeJson(body), StandardCharsets.UTF_8));
            }
            return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        } catch (Exception e) {
            throw new IllegalStateException("Graph 请求失败: " + e.getMessage(), e);
        }
    }

    private synchronized String token() {
        if (accessToken != null && System.currentTimeMillis() < tokenExpireAt - 60_000) {
            return accessToken;
        }
        String url = "https://login.microsoftonline.com/" + tenantId + "/oauth2/v2.0/token";
        String form = "client_id=" + enc(clientId)
                + "&client_secret=" + enc(clientSecret)
                + "&scope=" + enc("https://graph.microsoft.com/.default")
                + "&grant_type=client_credentials";
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                throw new IllegalStateException("Graph 获取 token 失败: " + response.body());
            }
            JsonNode node = JsonUtil.mapper().readTree(response.body());
            accessToken = node.path("access_token").asText();
            long expiresIn = node.path("expires_in").asLong(3600);
            tokenExpireAt = System.currentTimeMillis() + expiresIn * 1000;
            return accessToken;
        } catch (Exception e) {
            throw new IllegalStateException("Graph 获取 token 失败: " + e.getMessage(), e);
        }
    }

    private JsonNode read(HttpResponse<String> response) {
        if (response.statusCode() >= 400) {
            throw new IllegalStateException("Graph HTTP " + response.statusCode() + ": " + response.body());
        }
        try {
            return StringUtils.hasText(response.body())
                    ? JsonUtil.mapper().readTree(response.body()) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}
