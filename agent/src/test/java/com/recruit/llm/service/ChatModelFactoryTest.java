package com.recruit.llm.service;

import com.recruit.llm.entity.LlmModelConfig;
import dev.langchain4j.model.chat.ChatModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * ChatModelFactory 实例复用测试。
 * <p>
 * 只验证缓存键行为（构建对象不发网络请求），不涉及真实模型调用。
 */
class ChatModelFactoryTest {

    private AesEncryptor encryptor;
    private ChatModelFactory factory;

    @BeforeEach
    void setUp() {
        encryptor = mock(AesEncryptor.class);
        lenient().when(encryptor.decrypt(anyString())).thenReturn("sk-plain");
        factory = new ChatModelFactory(encryptor);
    }

    @Test
    void sameConfig_returnsSameInstance() {
        LlmModelConfig config = config("https://host/v1", "qwen2.5:7b", "cipher-1");

        ChatModel first = factory.build(config);
        ChatModel second = factory.build(config("https://host/v1", "qwen2.5:7b", "cipher-1"));

        // 配置没变（即使换了 entity 对象）也必须复用同一个实例，否则上层 AiService 缓存会全部失效
        assertThat(second).isSameAs(first);
    }

    @Test
    void changedConfig_rebuildsNewInstance() {
        ChatModel base = factory.build(config("https://host/v1", "qwen2.5:7b", "cipher-1"));

        ChatModel otherKey = factory.build(config("https://host/v1", "qwen2.5:7b", "cipher-2"));
        ChatModel otherBase = factory.build(config("https://other/v1", "qwen2.5:7b", "cipher-1"));
        ChatModel otherModel = factory.build(config("https://host/v1", "qwen-plus", "cipher-1"));

        // 密钥 / 地址 / 模型 ID 任一变化都要重新构建，避免用到旧配置
        assertThat(otherKey).isNotSameAs(base);
        assertThat(otherBase).isNotSameAs(base);
        assertThat(otherModel).isNotSameAs(base);
    }

    private LlmModelConfig config(String apiBase, String modelId, String apiKey) {
        LlmModelConfig c = new LlmModelConfig();
        c.setApiBase(apiBase);
        c.setModelId(modelId);
        c.setApiKey(apiKey);
        return c;
    }
}
