package com.recruit.tool.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * Agent 工具元数据，对应表 agent_tool。
 * <p>
 * toolCode 必须与 {@code @Tool(name = "...")} 方法名严格一致（如 listMails），
 * 这样"工具分类展示"与"实际可调用工具"能一一对应。
 */
@TableName("agent_tool")
public class AgentTool {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 工具编码（= @Tool 方法名），全局唯一 */
    private String toolCode;

    /** 工具展示名称 */
    private String toolName;

    /** 所属分类 id（tool_category.id） */
    private Long categoryId;

    /** 工具用途说明 */
    private String description;

    /** 1=启用，0=停用 */
    private Integer enabled;

    /** 风险级别：L0 只读 / L1 低风险写 / L2 需确认写（与 AgentToolCatalog 一致） */
    private String riskLevel;

    /** 1=写操作，0=只读 */
    private Integer writeOperation;

    /** 1=调用前需用户确认 */
    private Integer needConfirm;

    /** 默认超时（毫秒） */
    private Integer timeoutMs;

    /** 同分类内展示排序 */
    private Integer sort;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getToolCode() { return toolCode; }
    public void setToolCode(String toolCode) { this.toolCode = toolCode; }

    public String getToolName() { return toolName; }
    public void setToolName(String toolName) { this.toolName = toolName; }

    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public Integer getEnabled() { return enabled; }
    public void setEnabled(Integer enabled) { this.enabled = enabled; }

    public String getRiskLevel() { return riskLevel; }
    public void setRiskLevel(String riskLevel) { this.riskLevel = riskLevel; }

    public Integer getWriteOperation() { return writeOperation; }
    public void setWriteOperation(Integer writeOperation) { this.writeOperation = writeOperation; }

    public Integer getNeedConfirm() { return needConfirm; }
    public void setNeedConfirm(Integer needConfirm) { this.needConfirm = needConfirm; }

    public Integer getTimeoutMs() { return timeoutMs; }
    public void setTimeoutMs(Integer timeoutMs) { this.timeoutMs = timeoutMs; }

    public Integer getSort() { return sort; }
    public void setSort(Integer sort) { this.sort = sort; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
