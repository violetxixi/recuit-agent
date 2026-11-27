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
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 飞书日历同步：tenant_access_token + 日历事件创建/删除。
 * 配置：recruit.calendar.mode=feishu + app-id/app-secret/calendar-id。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "recruit.calendar.mode", havingValue = "feishu")
public class FeishuCalendarProvider implements CalendarProvider {

    @Value("${recruit.calendar.feishu.base-url:https://open.feishu.cn}")
    private String baseUrl;

    @Value("${recruit.calendar.feishu.app-id:}")
    private String appId;

    @Value("${recruit.calendar.feishu.app-secret:}")
    private String appSecret;

    @Value("${recruit.calendar.feishu.calendar-id:}")
    private String calendarId;

    @Value("${recruit.calendar.feishu.timeout-ms:10000}")
    private long timeoutMs;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private volatile String tenantToken;
    private volatile long tokenExpireAt;

    @Override
    public String providerName() {
        return "FEISHU";
    }

    @Override
    public boolean available() {
        return StringUtils.hasText(appId) && StringUtils.hasText(appSecret)
                && StringUtils.hasText(calendarId);
    }

    @Override
    public String publish(Invitation invitation, String icsContent) {
        if (!available()) {
            return null;
        }
        if (invitation.getInterviewTime() == null) {
            throw new IllegalStateException("面试时间为空，无法创建日历事件");
        }
        try {
            String token = tenantToken();
            long start = invitation.getInterviewTime().atZone(ZoneId.of("Asia/Shanghai")).toEpochSecond();
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("summary", invitation.getSubject());
            body.put("description", invitation.getBodySnapshot());
            body.put("start_time", Map.of("timestamp", String.valueOf(start), "timezone", "Asia/Shanghai"));
            body.put("end_time", Map.of("timestamp", String.valueOf(start + 3600), "timezone", "Asia/Shanghai"));
            body.put("need_notification", true);
            String url = baseUrl + "/open-apis/calendar/v4/calendars/" + calendarId + "/events";
            JsonNode response = request("POST", url, token, JsonUtil.safeJson(body));
            JsonNode event = response.path("data").path("event");
            String eventId = event.path("event_id").asText(null);
            if (!StringUtils.hasText(eventId)) {
                eventId = response.path("data").path("event_id").asText(null);
            }
            if (!StringUtils.hasText(eventId)) {
                throw new IllegalStateException("飞书未返回 event_id: " + response);
            }
            return eventId;
        } catch (Exception e) {
            throw new IllegalStateException("飞书日历创建失败: " + e.getMessage(), e);
        }
    }

    @Override
    public CalendarEventState fetch(String eventId) {
        if (!available() || !StringUtils.hasText(eventId)) {
            return null;
        }
        try {
            String token = tenantToken();
            String url = baseUrl + "/open-apis/calendar/v4/calendars/" + calendarId
                    + "/events/" + eventId;
            JsonNode response = request("GET", url, token, null);
            JsonNode event = response.path("data").path("event");
            String raw = event.path("status").asText("");
            String status = raw.toLowerCase().contains("cancel") ? "CANCELLED"
                    : (StringUtils.hasText(raw) ? raw.toUpperCase() : "ACTIVE");
            return new CalendarEventState(status, null, raw);
        } catch (Exception e) {
            log.warn("飞书日历查询失败 eventId={}: {}", eventId, e.getMessage());
            return null;
        }
    }

    @Override
    public void cancel(String eventId) {
        if (!available() || !StringUtils.hasText(eventId)) {
            return;
        }
        try {
            String token = tenantToken();
            String url = baseUrl + "/open-apis/calendar/v4/calendars/" + calendarId
                    + "/events/" + eventId;
            request("DELETE", url, token, null);
        } catch (Exception e) {
            log.warn("飞书日历删除失败 eventId={}: {}", eventId, e.getMessage());
        }
    }

    private String tenantToken() throws Exception {
        long now = System.currentTimeMillis();
        if (StringUtils.hasText(tenantToken) && tokenExpireAt > now + 60_000) {
            return tenantToken;
        }
        Map<String, Object> body = Map.of("app_id", appId, "app_secret", appSecret);
        String url = baseUrl + "/open-apis/auth/v3/tenant_access_token/internal";
        JsonNode response = request("POST", url, null, JsonUtil.safeJson(body));
        String token = response.path("tenant_access_token").asText(null);
        if (!StringUtils.hasText(token)) {
            throw new IllegalStateException("获取 tenant_access_token 失败: " + response);
        }
        long expire = response.path("expire").asLong(7200);
        tenantToken = token;
        tokenExpireAt = now + expire * 1000;
        return token;
    }

    private JsonNode request(String method, String url, String token, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofMillis(timeoutMs))
                .header("Content-Type", "application/json; charset=utf-8");
        if (StringUtils.hasText(token)) {
            builder.header("Authorization", "Bearer " + token);
        }
        switch (method) {
            case "POST" -> builder.POST(HttpRequest.BodyPublishers.ofString(
                    body == null ? "{}" : body, StandardCharsets.UTF_8));
            case "DELETE" -> builder.DELETE();
            default -> builder.GET();
        }
        HttpResponse<String> response = http.send(builder.build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (!StringUtils.hasText(response.body())) {
            if (response.statusCode() >= 400) {
                throw new IllegalStateException("飞书 HTTP " + response.statusCode());
            }
            return JsonUtil.mapper().createObjectNode();
        }
        JsonNode node = JsonUtil.mapper().readTree(response.body());
        int code = node.path("code").asInt(response.statusCode());
        if (response.statusCode() >= 400 || code != 0) {
            throw new IllegalStateException("飞书 HTTP " + response.statusCode() + " code=" + code
                    + " msg=" + node.path("msg").asText(""));
        }
        return node;
    }
}
