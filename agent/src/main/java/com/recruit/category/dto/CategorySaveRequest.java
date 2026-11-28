package com.recruit.category.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class CategorySaveRequest {

    @NotBlank(message = "分类名称不能为空")
    @Size(max = 32, message = "分类名称最多 32 字符")
    private String name;

    private Integer sort;

    private String description;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public Integer getSort() { return sort; }
    public void setSort(Integer sort) { this.sort = sort; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
}
