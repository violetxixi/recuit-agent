package com.recruit.llm.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 新增/更新模型配置的请求体。
 * 模型只分两类：PLATFORM 系统共享（仅 ROOT 管理）/ PRIVATE 私有（仅创建者可见可用）。
 */
public class LlmModelSaveRequest {

    @NotBlank(message = "模型名称不能为空")
    private String modelName;

    @NotBlank(message = "API 地址不能为空")
    private String apiBase;

    /** API 密钥（明文传入，落库前加密）；更新时为空或为脱敏占位符 **** 表示不修改原密钥 */
    private String apiKey;

    /** 模型标识，如 qwen3-coder-30b / deepseek-4.1-flash */
    @NotBlank(message = "模型标识不能为空")
    private String modelId;

    /** 模型分类 id（引用 sys_category），可空；若指定不存在的分类则拒绝 */
    private Long categoryId;

    /**
     * 模型可见范围：PLATFORM（系统共享，仅 ROOT 可设置）或 PRIVATE（私有）。
     * ROOT 新增时不传默认 PLATFORM（录入共享模型），显式传 PRIVATE 则为自己私有；
     * 普通用户固定 PRIVATE，传了也会被覆盖。
     * 见 {@link com.recruit.llm.enums.ModelScope}
     */
    private String modelScope;

    /** 状态：ENABLED / DISABLED，为空默认 ENABLED */
    private String status;

    private String remark;

    public String getModelName() { return modelName; }
    public void setModelName(String modelName) { this.modelName = modelName; }

    public String getApiBase() { return apiBase; }
    public void setApiBase(String apiBase) { this.apiBase = apiBase; }

    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }

    public String getModelId() { return modelId; }
    public void setModelId(String modelId) { this.modelId = modelId; }

    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }

    public String getModelScope() { return modelScope; }
    public void setModelScope(String modelScope) { this.modelScope = modelScope; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
}
