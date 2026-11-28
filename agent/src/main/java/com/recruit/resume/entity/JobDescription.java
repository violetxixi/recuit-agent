package com.recruit.resume.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 招聘岗位 JD 实体，对应表 job_description。
 * <p>
 * 归属唯一用户，所有查询都必须带 user_id 条件，ROOT 也不能跨用户读取。
 * 录入方式支持文本粘贴（source_type=TEXT）与文件上传抽取（source_type=FILE）。
 */
@TableName("job_description")
public class JobDescription {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 创建人 id（数据隔离维度） */
    private Long userId;

    /** 岗位名称 */
    private String title;

    /** 所属部门 */
    private String department;

    /** 薪资范围，如 20-30K */
    private String salaryRange;

    /** 岗位职责 */
    private String responsibilities;

    /** 任职要求 */
    private String requirements;

    /** 关键词（逗号分隔，供搜索） */
    private String keywords;

    /** 原始 JD 全文 */
    private String rawContent;

    /** 录入方式：TEXT / FILE */
    private String sourceType;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDepartment() { return department; }
    public void setDepartment(String department) { this.department = department; }

    public String getSalaryRange() { return salaryRange; }
    public void setSalaryRange(String salaryRange) { this.salaryRange = salaryRange; }

    public String getResponsibilities() { return responsibilities; }
    public void setResponsibilities(String responsibilities) { this.responsibilities = responsibilities; }

    public String getRequirements() { return requirements; }
    public void setRequirements(String requirements) { this.requirements = requirements; }

    public String getKeywords() { return keywords; }
    public void setKeywords(String keywords) { this.keywords = keywords; }

    public String getRawContent() { return rawContent; }
    public void setRawContent(String rawContent) { this.rawContent = rawContent; }

    public String getSourceType() { return sourceType; }
    public void setSourceType(String sourceType) { this.sourceType = sourceType; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
