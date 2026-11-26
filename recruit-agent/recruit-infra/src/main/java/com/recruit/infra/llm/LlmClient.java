package com.recruit.infra.llm;

import com.recruit.common.util.JsonUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Semaphore;

/**
 * OpenAI 兼容 LLM 适配器（DeepSeek 等）。
 * 未配置 Key 或调用失败时返回 empty，由上层降级为规则处理。
 */
@Slf4j
@Component
public class LlmClient {

    private final boolean enabled;
    private final String apiKey;
    private final String model;
    private final RestClient restClient;
    private final Semaphore semaphore;

    public LlmClient(@Value("${recruit.llm.enabled:false}") boolean enabled,
                     @Value("${recruit.llm.base-url:https://api.deepseek.com/v1}") String baseUrl,
                     @Value("${recruit.llm.api-key:}") String apiKey,
                     @Value("${recruit.llm.model:deepseek-chat}") String model,
                     @Value("${recruit.llm.timeout-seconds:60}") int timeoutSeconds,
                     @Value("${recruit.llm.max-concurrency:8}") int maxConcurrency) {
        this.enabled = enabled;
        this.apiKey = apiKey;
        this.model = model;
        this.semaphore = new Semaphore(maxConcurrency);
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(8));
        factory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader("Content-Type", "application/json")
                .build();
    }

    public boolean available() {
        return enabled && StringUtils.hasText(apiKey);
    }

    public String model() {
        return model;
    }

    /**
     * 请求结构化 JSON 输出。失败返回 empty（调用方降级）。
     */
    public Optional<String> completeJson(String systemPrompt, String userPrompt) {
        return doComplete(systemPrompt, userPrompt, true);
    }

    public Optional<String> chat(String systemPrompt, String userPrompt) {
        return doComplete(systemPrompt, userPrompt, false);
    }

    private Optional<String> doComplete(String systemPrompt, String userPrompt, boolean jsonMode) {
        if (!available()) {
            return Optional.empty();
        }
        boolean acquired = false;
        try {
            acquired = semaphore.tryAcquire();
            if (!acquired) {
                log.warn("LLM 并发已满，降级处理");
                return Optional.empty();
            }
            Map<String, Object> body = new java.util.HashMap<>();
            body.put("model", model);
            body.put("messages", List.of(
                    Map.of("role", "system", "content", systemPrompt),
                    Map.of("role", "user", "content", userPrompt)));
            body.put("temperature", jsonMode ? 0.1 : 0.4);
            if (jsonMode) {
                body.put("response_format", Map.of("type", "json_object"));
            }
            String response = restClient.post()
                    .uri("/chat/completions")
                    .header("Authorization", "Bearer " + apiKey)
                    .body(body)
                    .retrieve()
                    .body(String.class);
            Map<String, Object> parsed = JsonUtil.toMap(response);
            List<Map<String, Object>> choices = (List<Map<String, Object>>) parsed.get("choices");
            if (choices == null || choices.isEmpty()) {
                return Optional.empty();
            }
            Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
            String content = message == null ? null : String.valueOf(message.get("content"));
            return StringUtils.hasText(content) ? Optional.of(stripFence(content)) : Optional.empty();
        } catch (Exception e) {
            log.warn("LLM 调用失败，降级处理: {}", e.getMessage());
            return Optional.empty();
        } finally {
            if (acquired) {
                semaphore.release();
            }
        }
    }

    private String stripFence(String content) {
        String trimmed = content.trim();
        if (trimmed.startsWith("```")) {
            int start = trimmed.indexOf('\n');
            int end = trimmed.lastIndexOf("```");
            if (start > 0 && end > start) {
                return trimmed.substring(start + 1, end).trim();
            }
        }
        return trimmed;
    }
}
