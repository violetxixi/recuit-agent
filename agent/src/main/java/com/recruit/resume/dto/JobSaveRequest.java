package com.recruit.resume.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 新增/修改招聘 JD 的请求体。
 * <p>
 * 岗位名称为必填；其余字段可选。文件上传录入时，前端先调用 /jobs/upload 抽取文本，
 * 再把文本填入 responsibilities/requirements（或 rawContent）后提交本请求。
 */
public class JobSaveRequest {

    /** 岗位名称（必填） */
    @NotBlank(message = "岗位名称不能为空")
    private String title;

    /** 所属部门 */
    private String department;

    /** 薪资范围 */
    private String salaryRange;

    /** 岗位职责 */
    private String responsibilities;

    /** 任职要求 */
    private String requirements;

    /** 关键词（逗号分隔） */
    private String keywords;

    /** 原始 JD 全文（文件上传或粘贴的原始内容） */
    private String rawContent;

    /** 录入方式：TEXT / FILE，默认 TEXT */
    private String sourceType;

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
}
