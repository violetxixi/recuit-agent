package com.recruit.infra.calendar;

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
import java.util.Base64;

/**
 * CalDAV 日历同步：将 ICS 以 PUT 方式写入日历集合，返回资源 URL。
 * 配置：recruit.calendar.mode=caldav + recruit.calendar.caldav.url/username/password。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "recruit.calendar.mode", havingValue = "caldav")
public class CaldavCalendarProvider implements CalendarProvider {

    @Value("${recruit.calendar.caldav.url:}")
    private String calendarUrl;

    @Value("${recruit.calendar.caldav.username:}")
    private String username;

    @Value("${recruit.calendar.caldav.password:}")
    private String password;

    @Value("${recruit.calendar.caldav.timeout-ms:10000}")
    private long timeoutMs;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Override
    public String providerName() {
        return "CALDAV";
    }

    @Override
    public boolean available() {
        return StringUtils.hasText(calendarUrl);
    }

    @Override
    public String publish(Invitation invitation, String icsContent) {
        if (!available()) {
            return null;
        }
        if (!StringUtils.hasText(icsContent)) {
            throw new IllegalStateException("ICS 内容为空，无法写入 CalDAV");
        }
        try {
            URI uri = URI.create(eventUrl(invitation));
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(uri)
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Content-Type", "text/calendar; charset=utf-8")
                    .PUT(HttpRequest.BodyPublishers.ofString(icsContent, StandardCharsets.UTF_8));
            auth(builder);
            HttpResponse<String> response = http.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() >= 400) {
                throw new IllegalStateException("CalDAV HTTP " + response.statusCode());
            }
            return uri.toString();
        } catch (Exception e) {
            throw new IllegalStateException("CalDAV 写入失败: " + e.getMessage(), e);
        }
    }

    @Override
    public CalendarEventState fetch(String eventId) {
        if (!available() || !StringUtils.hasText(eventId)) {
            return null;
        }
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(eventId))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .GET();
            auth(builder);
            HttpResponse<String> response = http.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() == 404) {
                return new CalendarEventState("DELETED", null, "404");
            }
            if (response.statusCode() >= 400) {
                return null;
            }
            String body = response.body() == null ? "" : response.body();
            String status = body.contains("STATUS:CANCELLED") ? "CANCELLED" : "ACTIVE";
            String attendee = null;
            if (body.contains("PARTSTAT=DECLINED")) {
                attendee = "DECLINED";
            } else if (body.contains("PARTSTAT=ACCEPTED")) {
                attendee = "ACCEPTED";
            }
            return new CalendarEventState(status, attendee, status);
        } catch (Exception e) {
            log.warn("CalDAV 查询失败 url={}: {}", eventId, e.getMessage());
            return null;
        }
    }

    @Override
    public void cancel(String eventId) {
        if (!available() || !StringUtils.hasText(eventId)) {
            return;
        }
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(eventId))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .DELETE();
            auth(builder);
            http.send(builder.build(), HttpResponse.BodyHandlers.discarding());
        } catch (Exception e) {
            log.warn("CalDAV 删除失败 url={}: {}", eventId, e.getMessage());
        }
    }

    private String eventUrl(Invitation invitation) {
        String base = calendarUrl.endsWith("/") ? calendarUrl : calendarUrl + "/";
        return base + invitation.getId() + "@recruit-agent.ics";
    }

    private void auth(HttpRequest.Builder builder) {
        if (StringUtils.hasText(username)) {
            String token = Base64.getEncoder().encodeToString(
                    (username + ":" + (password == null ? "" : password)).getBytes(StandardCharsets.UTF_8));
            builder.header("Authorization", "Basic " + token);
        }
    }
}
