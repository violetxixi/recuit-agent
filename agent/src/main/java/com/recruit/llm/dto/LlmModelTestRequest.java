package com.recruit.llm.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 连接测试请求体。三个参数均为必填，apiKey 为明文（尚未落库）。
 */
public class LlmModelTestRequest {

    @NotBlank(message = "API 地址不能为空")
    private String apiBase;

    @NotBlank(message = "API 密钥不能为空")
    private String apiKey;

    @NotBlank(message = "模型标识不能为空")
    private String modelId;

    public String getApiBase() { return apiBase; }
    public void setApiBase(String apiBase) { this.apiBase = apiBase; }

    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }

    public String getModelId() { return modelId; }
    public void setModelId(String modelId) { this.modelId = modelId; }
}
