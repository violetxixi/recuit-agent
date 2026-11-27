package com.recruit.infra.ocr;

import com.fasterxml.jackson.databind.JsonNode;
import com.recruit.common.util.JsonUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * HTTP OCR 适配器（P1 FR-RESUME-04）。
 * 契约：POST multipart/form-data（字段名 file），响应 JSON 包含 text / data.text / result.text 之一。
 * 仅在 recruit.ocr.provider=http 时启用，未配置 endpoint 时 available()=false。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "recruit.ocr.provider", havingValue = "http")
public class HttpOcrProvider implements OcrProvider {

    @Value("${recruit.ocr.enabled:false}")
    private boolean enabled;

    @Value("${recruit.ocr.endpoint:}")
    private String endpoint;

    @Value("${recruit.ocr.api-key:}")
    private String apiKey;

    @Value("${recruit.ocr.timeout-ms:15000}")
    private long timeoutMs;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Override
    public boolean available() {
        return enabled && StringUtils.hasText(endpoint);
    }

    @Override
    public String extract(byte[] content, String mimeType) {
        if (!available() || content == null || content.length == 0) {
            return null;
        }
        try {
            String boundary = "----RecruitOcr" + System.currentTimeMillis();
            byte[] body = buildBody(boundary, content, mimeType);
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body));
            if (StringUtils.hasText(apiKey)) {
                builder.header("Authorization", "Bearer " + apiKey);
            }
            HttpResponse<String> response = http.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() >= 400) {
                throw new IllegalStateException("HTTP " + response.statusCode() + ": " + response.body());
            }
            return parseText(response.body());
        } catch (Exception e) {
            log.warn("OCR 识别失败 endpoint={}: {}", endpoint, e.getMessage());
            return null;
        }
    }

    private byte[] buildBody(String boundary, byte[] content, String mimeType) throws Exception {
        String type = StringUtils.hasText(mimeType) ? mimeType : "image/png";
        String fileName = type.contains("jpeg") || type.contains("jpg") ? "resume.jpg" : "resume.png";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(out, "--" + boundary + "\r\n");
        write(out, "Content-Disposition: form-data; name=\"file\"; filename=\"" + fileName + "\"\r\n");
        write(out, "Content-Type: " + type + "\r\n\r\n");
        out.write(content);
        write(out, "\r\n--" + boundary + "--\r\n");
        return out.toByteArray();
    }

    private void write(ByteArrayOutputStream out, String text) throws Exception {
        out.write(text.getBytes(StandardCharsets.UTF_8));
    }

    private String parseText(String body) {
        if (!StringUtils.hasText(body)) {
            return null;
        }
        String trimmed = body.trim();
        if (!trimmed.startsWith("{")) {
            return trimmed;
        }
        try {
            JsonNode node = JsonUtil.mapper().readTree(trimmed);
            String text = firstText(node, "text");
            if (text == null) {
                text = firstText(node.path("data"), "text");
            }
            if (text == null) {
                text = firstText(node.path("result"), "text");
            }
            if (text == null && node.hasNonNull("content")) {
                text = node.get("content").asText();
            }
            return StringUtils.hasText(text) ? text : null;
        } catch (Exception e) {
            log.debug("OCR 响应非标准 JSON: {}", e.getMessage());
            return null;
        }
    }

    private String firstText(JsonNode node, String field) {
        if (node == null || node.isMissingNode() || !node.hasNonNull(field)) {
            return null;
        }
        return node.get(field).asText();
    }
}
