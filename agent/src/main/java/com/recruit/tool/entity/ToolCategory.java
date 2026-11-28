package com.recruit.tool.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * Agent 工具分类，对应表 tool_category。
 * <p>
 * 层级通过 parentId 维护（parentId 为 null 表示顶级分类）；
 * code 为统一命名编码（大写字母/数字/下划线，如 MAIL / MAIL_QUERY），全局唯一，用于程序检索。
 */
@TableName("tool_category")
public class ToolCategory {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 父分类 id，null 表示顶级分类 */
    private Long parentId;

    /** 分类编码，全局唯一 */
    private String code;

    /** 分类名称 */
    private String name;

    /** 展示排序，数值越小越靠前 */
    private Integer sort;

    private String description;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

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

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
