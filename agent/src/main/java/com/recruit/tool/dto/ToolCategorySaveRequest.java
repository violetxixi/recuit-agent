package com.recruit.tool.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 工具分类新增/编辑请求。
 * <p>
 * code 命名规范：大写字母开头，仅允许大写字母、数字、下划线（如 MAIL / MAIL_QUERY）。
 */
public class ToolCategorySaveRequest {

    @NotBlank(message = "分类编码不能为空")
    @Pattern(regexp = "^[A-Z][A-Z0-9_]{0,63}$",
            message = "分类编码需大写字母开头，仅允许大写字母、数字、下划线，最长 64 位")
    private String code;

    @NotBlank(message = "分类名称不能为空")
    @Size(max = 64, message = "分类名称最长 64 位")
    private String name;

    /** 父分类 id，null 表示顶级分类 */
    private Long parentId;

    private Integer sort;

    @Size(max = 255, message = "描述最长 255 位")
    private String description;

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public Long getParentId() { return parentId; }
    public void setParentId(Long parentId) { this.parentId = parentId; }

    public Integer getSort() { return sort; }
    public void setSort(Integer sort) { this.sort = sort; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
}
