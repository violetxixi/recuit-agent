package com.recruit.llm.service;

import com.recruit.llm.config.LlmProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AesEncryptor 单元测试：验证加解密可逆、空串行为。无需 Spring 上下文与 DB。
 */
class AesEncryptorTest {

    private AesEncryptor encryptor;

    @BeforeEach
    void setUp() {
        LlmProperties properties = new LlmProperties();
        properties.setEncryptKey("test-secret-key-1234");
        encryptor = new AesEncryptor(properties);
    }

    @Test
    void encryptDecryptReversible() {
        String plain = "sk-abc123456";
        String cipher = encryptor.encrypt(plain);

        assertThat(cipher).isNotBlank().isNotEqualTo(plain);
        assertThat(encryptor.decrypt(cipher)).isEqualTo(plain);
    }

    @Test
    void emptyStringEncryptDecryptReturnsEmpty() {
        assertThat(encryptor.encrypt("")).isEmpty();
        assertThat(encryptor.decrypt("")).isEmpty();
        assertThat(encryptor.decrypt(null)).isEmpty();
    }

    @Test
    void samePlainProducesDifferentCipher() {
        // GCM 模式每次使用随机 IV，相同明文产生不同密文
        assertThat(encryptor.encrypt("same-key"))
                .isNotEqualTo(encryptor.encrypt("same-key"));
    }
}
