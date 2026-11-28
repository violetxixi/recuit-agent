package com.recruit.tool.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * 工具分类树节点（GET /tools/categories 返回）。
 * <p>
 * 展示逻辑：按 sort 升序递归组装 children；每个节点直接挂载自己分类下的工具（tools），
 * 前端用树形结构导航 + 右侧工具列表即可完成"按分类检索定位"。
 */
public class ToolCategoryNode {

    private Long id;
    private Long parentId;
    private String code;
    private String name;
    private Integer sort;
    private String description;

    /** 子分类（递归） */
    private List<ToolCategoryNode> children = new ArrayList<>();

    /** 该分类直接包含的工具 */
    private List<AgentToolView> tools = new ArrayList<>();

    public ToolCategoryNode() {
    }

    public ToolCategoryNode(Long id, Long parentId, String code, String name, Integer sort, String description) {
        this.id = id;
        this.parentId = parentId;
        this.code = code;
        this.name = name;
        this.sort = sort;
        this.description = description;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getParentId() { return parentId; }
    public void setParentId(Long parentId) { this.parentId = parentId; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public Integer getSort() { return sort; }
    public void setSort(Integer sort) { this.sort = sort; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public List<ToolCategoryNode> getChildren() { return children; }
    public void setChildren(List<ToolCategoryNode> children) { this.children = children; }

    public List<AgentToolView> getTools() { return tools; }
    public void setTools(List<AgentToolView> tools) { this.tools = tools; }
}
