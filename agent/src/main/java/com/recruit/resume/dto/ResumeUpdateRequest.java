package com.recruit.resume.dto;

import java.math.BigDecimal;

/**
 * 简历结构化字段人工修正请求。
 * <p>
 * 只覆盖非 null 字段（null 表示不修改），因此前端可以只提交被改动的字段。
 * 解析失败的简历也可以借此人工补齐关键信息，无需重新上传文件。
 */
public class ResumeUpdateRequest {

    private String name;
    private String phone;
    private String email;
    private BigDecimal workYears;
    private String education;
    private String school;
    private String major;
    private String workExperience;
    private String skills;
    /** 可选：人工粘贴/修正简历全文 */
    private String rawText;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public BigDecimal getWorkYears() { return workYears; }
    public void setWorkYears(BigDecimal workYears) { this.workYears = workYears; }

    public String getEducation() { return education; }
    public void setEducation(String education) { this.education = education; }

    public String getSchool() { return school; }
    public void setSchool(String school) { this.school = school; }

    public String getMajor() { return major; }
    public void setMajor(String major) { this.major = major; }

    public String getWorkExperience() { return workExperience; }
    public void setWorkExperience(String workExperience) { this.workExperience = workExperience; }

    public String getSkills() { return skills; }
    public void setSkills(String skills) { this.skills = skills; }

    public String getRawText() { return rawText; }
    public void setRawText(String rawText) { this.rawText = rawText; }
}
