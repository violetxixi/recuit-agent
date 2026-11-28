package com.recruit.llm.service;

import com.recruit.llm.config.LlmProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AES 加解密工具，用于 api_key 落库加密 / 出库解密。
 * <p>
 * 算法 AES/GCM/NoPadding（认证加密，防篡改）：
 * - 每次加密生成随机 12 字节 IV，密文格式为 Base64(IV + 密文 + 认证 tag)。
 * - 解密时从密文前部拆出 IV，再做认证解密；篡改密文会抛 AEADBadTagException。
 * 密钥取配置项 llm.encrypt-key 的前 16 字节。空串加解密仍返回空串，便于"未填密钥"场景。
 * <p>
 * 注意：GCM 与旧 ECB 密文不兼容，切换算法后需清空表或重填密钥。
 */
@Component
public class AesEncryptor {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;          // GCM 推荐 IV 长度 12 字节
    private static final int TAG_LENGTH_BIT = 128;    // 认证 tag 长度 128 位

    private final SecretKeySpec keySpec;
    private final SecureRandom secureRandom = new SecureRandom();

    public AesEncryptor(LlmProperties properties) {
        byte[] raw = properties.getEncryptKey().getBytes(StandardCharsets.UTF_8);
        byte[] key = new byte[16];
        System.arraycopy(raw, 0, key, 0, Math.min(raw.length, 16));
        this.keySpec = new SecretKeySpec(key, "AES");
    }

    /** 加密：明文 -> Base64(IV + 密文) */
    public String encrypt(String plain) {
        if (plain == null || plain.isEmpty()) {
            return "";
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, new GCMParameterSpec(TAG_LENGTH_BIT, iv));
            byte[] cipherText = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            // 拼接 IV + 密文（含 tag），统一 Base64 存储
            byte[] combined = new byte[iv.length + cipherText.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(cipherText, 0, combined, iv.length, cipherText.length);
            return Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new IllegalStateException("AES 加密失败", e);
        }
    }

    /** 解密：Base64(IV + 密文) -> 明文 */
    public String decrypt(String cipherText) {
        if (cipherText == null || cipherText.isEmpty()) {
            return "";
        }
        try {
            byte[] combined = Base64.getDecoder().decode(cipherText);
            if (combined.length <= IV_LENGTH) {
                throw new IllegalStateException("密文长度非法");
            }
            byte[] iv = new byte[IV_LENGTH];
            byte[] data = new byte[combined.length - IV_LENGTH];
            System.arraycopy(combined, 0, iv, 0, IV_LENGTH);
            System.arraycopy(combined, IV_LENGTH, data, 0, data.length);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(TAG_LENGTH_BIT, iv));
            return new String(cipher.doFinal(data), StandardCharsets.UTF_8);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("AES 解密失败", e);
        }
    }
}
