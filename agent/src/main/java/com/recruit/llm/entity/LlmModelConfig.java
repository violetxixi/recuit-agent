package com.recruit.llm.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * LLM 模型配置实体，对应表 llm_model_config。
 * <p>
 * apiKey 字段在入库前由 Service 层做 AES 加密，出库后解密使用；本实体不感知加解密。
 */
@TableName("llm_model_config")
public class LlmModelConfig {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 模型展示名称 */
    private String modelName;

    /**
     * 可见范围：PLATFORM（系统共享）/ PRIVATE（仅创建者），见 {@link com.recruit.llm.enums.ModelScope}。
     * 数据库列 NOT NULL DEFAULT 'PRIVATE'。
     */
    private String modelScope;

    /** 创建者 userId（共享模型为 ROOT 的 userId） */
    private Long createdBy;

    /** 模型分类（引用 sys_category.id，可空） */
    private Long categoryId;

    /** 分类名称（非 DB 字段，list/detail 返回时动态关联填充） */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String categoryName;

    /** OpenAI 兼容服务的 base url，如 https://api.deepseek.com */
    private String apiBase;

    /** API 密钥（AES 加密后存储） */
    private String apiKey;

    /** 模型标识，如 qwen3-coder-30b / deepseek-4.1-flash */
    private String modelId;

    /** 是否系统默认共享模型：1 是，0 否；全局仅一条可为 1，供未单独激活模型的用户兜底 */
    private Integer isActive;

    /** 状态：ENABLED / DISABLED */
    private String status;

    private String remark;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getModelName() { return modelName; }
    public void setModelName(String modelName) { this.modelName = modelName; }

    public String getModelScope() { return modelScope; }
    public void setModelScope(String modelScope) { this.modelScope = modelScope; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }

    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }
    public String getCategoryName() { return categoryName; }
    public void setCategoryName(String categoryName) { this.categoryName = categoryName; }

    public String getApiBase() { return apiBase; }
    public void setApiBase(String apiBase) { this.apiBase = apiBase; }

    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }

    public String getModelId() { return modelId; }
    public void setModelId(String modelId) { this.modelId = modelId; }

    public Integer getIsActive() { return isActive; }
    public void setIsActive(Integer isActive) { this.isActive = isActive; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
