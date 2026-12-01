package com.recruit.tool.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Agent 工具新增/编辑请求。
 * <p>
 * toolCode 对应 @Tool 方法名，采用小驼峰命名（如 listMails）。
 */
public class AgentToolSaveRequest {

    @NotBlank(message = "工具编码不能为空")
    @Pattern(regexp = "^[a-zA-Z][a-zA-Z0-9_]{0,63}$",
            message = "工具编码需字母开头，仅允许字母、数字、下划线，最长 64 位")
    private String toolCode;

    @NotBlank(message = "工具名称不能为空")
    @Size(max = 64, message = "工具名称最长 64 位")
    private String toolName;

    @NotNull(message = "所属分类不能为空")
    private Long categoryId;

    @Size(max = 512, message = "描述最长 512 位")
    private String description;

    /** true=启用，false=停用；为空默认启用 */
    private Boolean enabled;

    private Integer sort;

    /** 风险级别：L0 只读 / L1 低风险写 / L2 需确认写 / L3 极高风险 */
    @Pattern(regexp = "^L[0-3]$", message = "风险级别必须为 L0/L1/L2/L3")
    private String riskLevel;

    /** true=写操作，false=只读；为空默认只读 */
    private Boolean writeOperation;

    /** true=调用前需用户确认；为空默认不需要 */
    private Boolean needConfirm;

    /** 默认超时（毫秒），为空默认 10000 */
    @Min(value = 500, message = "超时不能小于 500ms")
    @Max(value = 600000, message = "超时不能超过 600000ms")
    private Integer timeoutMs;

    public String getToolCode() { return toolCode; }
    public void setToolCode(String toolCode) { this.toolCode = toolCode; }

    public String getToolName() { return toolName; }
    public void setToolName(String toolName) { this.toolName = toolName; }

    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }

    public Integer getSort() { return sort; }
    public void setSort(Integer sort) { this.sort = sort; }

    public String getRiskLevel() { return riskLevel; }
    public void setRiskLevel(String riskLevel) { this.riskLevel = riskLevel; }

    public Boolean getWriteOperation() { return writeOperation; }
    public void setWriteOperation(Boolean writeOperation) { this.writeOperation = writeOperation; }

    public Boolean getNeedConfirm() { return needConfirm; }
    public void setNeedConfirm(Boolean needConfirm) { this.needConfirm = needConfirm; }

    public Integer getTimeoutMs() { return timeoutMs; }
    public void setTimeoutMs(Integer timeoutMs) { this.timeoutMs = timeoutMs; }
}
