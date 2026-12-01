package com.recruit.tool.dto;

/**
 * 工具视图（列表/树节点内返回），比实体多带了分类名称，便于前端直接展示。
 */
public class AgentToolView {

    private Long id;
    private String toolCode;
    private String toolName;
    private Long categoryId;
    private String categoryName;
    private String description;
    private Integer enabled;
    private Integer sort;
    /** 风险级别：L0-L3 */
    private String riskLevel;
    /** 1=写操作，0=只读 */
    private Integer writeOperation;
    /** 1=调用前需用户确认 */
    private Integer needConfirm;
    /** 默认超时（毫秒） */
    private Integer timeoutMs;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getToolCode() { return toolCode; }
    public void setToolCode(String toolCode) { this.toolCode = toolCode; }

    public String getToolName() { return toolName; }
    public void setToolName(String toolName) { this.toolName = toolName; }

    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }

    public String getCategoryName() { return categoryName; }
    public void setCategoryName(String categoryName) { this.categoryName = categoryName; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public Integer getEnabled() { return enabled; }
    public void setEnabled(Integer enabled) { this.enabled = enabled; }

    public Integer getSort() { return sort; }
    public void setSort(Integer sort) { this.sort = sort; }

    public String getRiskLevel() { return riskLevel; }
    public void setRiskLevel(String riskLevel) { this.riskLevel = riskLevel; }

    public Integer getWriteOperation() { return writeOperation; }
    public void setWriteOperation(Integer writeOperation) { this.writeOperation = writeOperation; }

    public Integer getNeedConfirm() { return needConfirm; }
    public void setNeedConfirm(Integer needConfirm) { this.needConfirm = needConfirm; }

    public Integer getTimeoutMs() { return timeoutMs; }
    public void setTimeoutMs(Integer timeoutMs) { this.timeoutMs = timeoutMs; }
}
