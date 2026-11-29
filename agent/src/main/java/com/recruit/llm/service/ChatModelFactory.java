package com.recruit.llm.service;

import com.recruit.llm.entity.LlmModelConfig;
import com.recruit.llm.support.Utf8SseHttpClientBuilder;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * ChatModel 工厂：根据数据库中的模型配置动态构建 LangChain4j 模型实例。
 * <p>
 * 统一使用 {@link OpenAiChatModel}，通过 baseUrl 对接所有 OpenAI 兼容服务
 * （通义千问兼容模式、DeepSeek、OpenAI 官方等），因此新增兼容模型无需改此处逻辑。
 * apiKey 在构建前由 {@link AesEncryptor} 解密。
 * <p>
 * <b>实例复用</b>：{@link OpenAiChatModel} 内部持有 HTTP 客户端，每次对话都新建既浪费资源，
 * 又会让上层（如 Agent 的 AiService）缓存全部失效。因此这里按
 * 「apiBase + modelId + apiKey(密文)」做键缓存实例：配置不变则复用，
 * 配置被修改（换地址/换模型/换密钥）自然命中新键并重新构建，无需显式失效。
 * 用访问序 LRU + 上限，防止长期运行内存无限增长。
 */
@Component
public class ChatModelFactory {

    /** 缓存上限：每个实例持有一个 HTTP 客户端，32 个足够覆盖多用户多模型场景 */
    private static final int MAX_CACHED_MODELS = 32;

    /** 默认请求超时：对话/工具调用场景（180s） */
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(180);

    private final AesEncryptor encryptor;

    /** 键 = 配置指纹，值 = 模型实例；accessOrder=true 实现 LRU */
    private final Map<String, ChatModel> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, ChatModel> eldest) {
                    return size() > MAX_CACHED_MODELS;
                }
            });

    /** 流式模型缓存：与同步模型分开，避免两条链路的超时/配置互相覆盖 */
    private final Map<String, StreamingChatModel> streamingCache = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, StreamingChatModel> eldest) {
                    return size() > MAX_CACHED_MODELS;
                }
            });

    public ChatModelFactory(AesEncryptor encryptor) {
        this.encryptor = encryptor;
    }

    /**
     * 按模型配置取 ChatModel：配置未变化时复用已构建实例，变化时重新构建。
     * 注意：本方法仅构建对象，不发起网络请求；密钥为空也能构建，调用时才会报错。
     */
    public ChatModel build(LlmModelConfig config) {
        return build(config, DEFAULT_TIMEOUT);
    }

    /**
     * 指定超时时间构建 ChatModel。
     * <p>
     * 邮件自动分类需要按场景控制单封耗时（默认 15s），因此按「配置指纹 + 超时」缓存实例：
     * 同一模型同时存在对话（180s）与分类（15s）两种实例，各自复用互不干扰。
     */
    public ChatModel build(LlmModelConfig config, Duration timeout) {
        Duration effective = timeout == null ? DEFAULT_TIMEOUT : timeout;
        String key = cacheKey(config) + "|" + effective.toMillis();
        // 用密文做键：不解密即可判断"是否同一份配置"，命中缓存时省掉一次 AES 解密
        return cache.computeIfAbsent(key, k -> doBuild(config, effective));
    }

    /**
     * 构建流式 ChatModel（SSE/Token 流式输出使用）。
     * <p>
     * 与同步模型一样按配置指纹 + 超时缓存：流式模型内部同样持有 HTTP 客户端，
     * 每次请求新建会浪费连接池，也会让 AiServices 代理缓存失效。
     */
    public StreamingChatModel buildStreaming(LlmModelConfig config) {
        return buildStreaming(config, DEFAULT_TIMEOUT);
    }

    public StreamingChatModel buildStreaming(LlmModelConfig config, Duration timeout) {
        Duration effective = timeout == null ? DEFAULT_TIMEOUT : timeout;
        String key = cacheKey(config) + "|" + effective.toMillis();
        return streamingCache.computeIfAbsent(key, k -> doBuildStreaming(config, effective));
    }

    private StreamingChatModel doBuildStreaming(LlmModelConfig config, Duration timeout) {
        String plainKey = encryptor.decrypt(config.getApiKey());
        return OpenAiStreamingChatModel.builder()
                // 关键：langchain4j 1.0.0 的 SSE 解析器未指定字符集，中文 Windows（默认 GBK）
                // 会把 UTF-8 字节按 GBK 解码导致流式回复乱码。这里注入 UTF-8 解析包装器修复。
                .httpClientBuilder(new Utf8SseHttpClientBuilder())
                .apiKey(plainKey)
                .baseUrl(config.getApiBase())
                .modelName(config.getModelId())
                .temperature(0.7)
                // 流式模型没有 maxRetries：流式请求失败直接回调 onError，由上层转成友好提示
                .timeout(timeout)
                .logRequests(true)
                .logResponses(true)
                .build();
    }

    private ChatModel doBuild(LlmModelConfig config, Duration timeout) {        String plainKey = encryptor.decrypt(config.getApiKey());
        return OpenAiChatModel.builder()
                .apiKey(plainKey)
                .baseUrl(config.getApiBase())
                .modelName(config.getModelId())
                .temperature(0.7)
                // 本地 7B 模型（尤其经 Ollama/Cloudflare 隧道时）生成一段中等长度回答常超过 60s，
                // 默认放宽到 180s，避免"工具已查到数据但模型总结超时"
                .timeout(timeout)
                // 不再自动重试：一次超时已经等 180s，重试会让用户等 6 分钟且前端也会超时
                .maxRetries(0)
                // 打开请求/响应日志（配合 logging.level.dev.langchain4j=debug），
                // 模型连通性异常时可直接从日志看到真实请求 URL 与服务端原始返回
                .logRequests(true)
                .logResponses(true)
                .build();
    }

    /** 配置指纹：任一影响连接/鉴权的字段变化都会产生新键 */
    private String cacheKey(LlmModelConfig config) {
        return config.getApiBase() + "|" + config.getModelId() + "|" + config.getApiKey();
    }
}
