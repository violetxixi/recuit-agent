package com.recruit.llm.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * LLM 模块配置属性，对应 application.yml 中 llm.* 前缀。
 * <p>
 * encryptKey：AES 加解密 apiKey 所用的密钥（16/24/32 字节有效，此处取前 16 字节）。
 * 系统不再内置任何预设模型，模型全部由 ROOT（共享模型）或用户（私有模型）通过接口录入。
 */
@ConfigurationProperties(prefix = "llm")
public class LlmProperties {

    private String encryptKey = "recruit-agent-default-key";

    public String getEncryptKey() { return encryptKey; }
    public void setEncryptKey(String encryptKey) { this.encryptKey = encryptKey; }
}
