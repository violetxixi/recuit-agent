package com.recruit.resume.dto;

import com.recruit.resume.entity.Resume;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 简历展示对象。
 * <p>
 * rawText 可能非常大，列表接口不返回（置 null），详情接口才返回，避免列表响应体过大。
 */
public class ResumeVO {

    private Long id;
    private String fileName;
    private String fileType;
    private Long fileSize;
    private String parseStatus;
    private String parseError;
    private String name;
    private String phone;
    private String email;
    private BigDecimal workYears;
    private String education;
    private String school;
    private String major;
    private String workExperience;
    private String skills;
    private String rawText;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    /** 实体转 VO */
    public static ResumeVO from(Resume r, boolean includeRawText) {
        ResumeVO vo = new ResumeVO();
        vo.id = r.getId();
        vo.fileName = r.getFileName();
        vo.fileType = r.getFileType();
        vo.fileSize = r.getFileSize();
        vo.parseStatus = r.getParseStatus();
        vo.parseError = r.getParseError();
        vo.name = r.getName();
        vo.phone = r.getPhone();
        vo.email = r.getEmail();
        vo.workYears = r.getWorkYears();
        vo.education = r.getEducation();
        vo.school = r.getSchool();
        vo.major = r.getMajor();
        vo.workExperience = r.getWorkExperience();
        vo.skills = r.getSkills();
        vo.rawText = includeRawText ? r.getRawText() : null;
        vo.createTime = r.getCreateTime();
        vo.updateTime = r.getUpdateTime();
        return vo;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }

    public String getFileType() { return fileType; }
    public void setFileType(String fileType) { this.fileType = fileType; }

    public Long getFileSize() { return fileSize; }
    public void setFileSize(Long fileSize) { this.fileSize = fileSize; }

    public String getParseStatus() { return parseStatus; }
    public void setParseStatus(String parseStatus) { this.parseStatus = parseStatus; }

    public String getParseError() { return parseError; }
    public void setParseError(String parseError) { this.parseError = parseError; }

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

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
