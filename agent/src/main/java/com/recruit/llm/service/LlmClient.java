package com.recruit.llm.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/**
 * LLM 调用客户端，基于 OpenAI 兼容协议。
 * <p>
 * 所有兼容 OpenAI 的服务（通义千问兼容模式、DeepSeek、OpenAI 官方等）统一对接：
 * - 连接测试：GET {apiBase}/models
 * - 对话调用：POST {apiBase}/chat/completions
 * 鉴权统一使用 Authorization: Bearer {apiKey}。
 * <p>
 * 扩展性：新增模型类型时，只要其服务遵循 OpenAI 兼容协议即可直接复用；
 * 若某厂商协议差异较大，可在此类按厂商分支构造请求，主流程不变。
 */
@Component
public class LlmClient {

    private static final Logger log = LoggerFactory.getLogger(LlmClient.class);

    /**
     * 连接测试：调用 /models 端点，仅验证地址 + 密钥可达，不消耗对话 token。
     *
     * @param apiBase 服务 base url
     * @param apiKey  明文密钥
     * @param modelId 模型标识（仅用于日志，不参与 /models 请求）
     * @return 测试结果
     */
    public TestResult testConnection(String apiBase, String apiKey, String modelId) {
        try {
            RestClient client = buildClient(apiBase, apiKey);
            Map<?, ?> resp = client.get().uri("/models").retrieve().body(Map.class);
            log.debug("模型连接测试成功 apiBase={}, modelId={}", apiBase, modelId);
            return new TestResult(true, "连接成功", resp);
        } catch (Exception e) {
            log.warn("模型连接测试失败 apiBase={}, modelId={}, error={}", apiBase, modelId, e.getMessage());
            return new TestResult(false, "连接失败: " + e.getMessage(), null);
        }
    }

    /**
     * 同步对话调用：POST /chat/completions，返回模型回复文本。
     *
     * @param apiBase  服务 base url
     * @param apiKey   明文密钥（调用方负责解密）
     * @param modelId  模型标识
     * @param prompt   用户消息
     * @return 模型回复内容
     */
    public String chat(String apiBase, String apiKey, String modelId, String prompt) {
        RestClient client = buildClient(apiBase, apiKey);
        Map<String, Object> body = Map.of(
                "model", modelId,
                "messages", List.of(Map.of("role", "user", "content", prompt)),
                "stream", false
        );
        Map<?, ?> resp = client.post().uri("/chat/completions").body(body).retrieve().body(Map.class);
        return extractContent(resp);
    }

    /** 从 OpenAI 兼容响应中提取 choices[0].message.content */
    @SuppressWarnings("unchecked")
    private String extractContent(Map<?, ?> resp) {
        if (resp == null) {
            return "";
        }
        Object choicesObj = resp.get("choices");
        if (!(choicesObj instanceof List<?> choices) || choices.isEmpty()) {
            return "";
        }
        Object first = choices.get(0);
        if (!(first instanceof Map<?, ?> choice)) {
            return "";
        }
        Object messageObj = choice.get("message");
        if (!(messageObj instanceof Map<?, ?> message)) {
            return "";
        }
        Object content = message.get("content");
        return content == null ? "" : content.toString();
    }

    private RestClient buildClient(String apiBase, String apiKey) {
        return RestClient.builder()
                .baseUrl(apiBase)
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .defaultHeader("Content-Type", "application/json")
                .build();
    }

    /** 连接测试结果 */
    public record TestResult(boolean success, String message, Object data) {
    }
}
