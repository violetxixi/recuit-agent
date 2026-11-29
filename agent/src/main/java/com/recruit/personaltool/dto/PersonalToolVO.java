package com.recruit.personaltool.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 个人工具展示对象。
 * <p>
 * {@code params}/{@code config} 返回解析后的结构，便于前端直接回填表单；
 * 敏感凭据只返回是否已配置（{@code hasSecret}）与脱敏占位符，绝不返回明文/密文。
 */
public class PersonalToolVO {

    private Long id;
    private String toolCode;
    private String toolName;
    private String toolType;
    private String description;
    private List<ParamDefinition> params;
    private Map<String, Object> config;
    /** 是否已配置凭据 */
    private boolean hasSecret;
    /** 脱敏占位符：有凭据时固定为 ****，前端原样回传表示不修改 */
    private String secretMasked;
    private boolean enabled;
    private boolean needConfirm;
    private Integer timeoutMs;
    private Long callCount;
    private LocalDateTime lastCallTime;
    private Boolean lastCallSuccess;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getToolCode() { return toolCode; }
    public void setToolCode(String toolCode) { this.toolCode = toolCode; }

    public String getToolName() { return toolName; }
    public void setToolName(String toolName) { this.toolName = toolName; }

    public String getToolType() { return toolType; }
    public void setToolType(String toolType) { this.toolType = toolType; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public List<ParamDefinition> getParams() { return params; }
    public void setParams(List<ParamDefinition> params) { this.params = params; }

    public Map<String, Object> getConfig() { return config; }
    public void setConfig(Map<String, Object> config) { this.config = config; }

    public boolean isHasSecret() { return hasSecret; }
    public void setHasSecret(boolean hasSecret) { this.hasSecret = hasSecret; }

    public String getSecretMasked() { return secretMasked; }
    public void setSecretMasked(String secretMasked) { this.secretMasked = secretMasked; }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public boolean isNeedConfirm() { return needConfirm; }
    public void setNeedConfirm(boolean needConfirm) { this.needConfirm = needConfirm; }

    public Integer getTimeoutMs() { return timeoutMs; }
    public void setTimeoutMs(Integer timeoutMs) { this.timeoutMs = timeoutMs; }

    public Long getCallCount() { return callCount; }
    public void setCallCount(Long callCount) { this.callCount = callCount; }

    public LocalDateTime getLastCallTime() { return lastCallTime; }
    public void setLastCallTime(LocalDateTime lastCallTime) { this.lastCallTime = lastCallTime; }

    public Boolean getLastCallSuccess() { return lastCallSuccess; }
    public void setLastCallSuccess(Boolean lastCallSuccess) { this.lastCallSuccess = lastCallSuccess; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
