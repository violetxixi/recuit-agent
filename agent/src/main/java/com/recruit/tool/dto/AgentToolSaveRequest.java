package com.recruit.tool.dto;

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
}
