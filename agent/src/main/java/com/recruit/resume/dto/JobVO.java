package com.recruit.resume.dto;

import com.recruit.resume.entity.JobDescription;

import java.time.LocalDateTime;

/** 招聘 JD 展示对象 */
public class JobVO {

    private Long id;
    private String title;
    private String department;
    private String salaryRange;
    private String responsibilities;
    private String requirements;
    private String keywords;
    private String rawContent;
    private String sourceType;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    /** 实体转 VO（不含 userId，避免暴露内部隔离字段） */
    public static JobVO from(JobDescription jd) {
        JobVO vo = new JobVO();
        vo.id = jd.getId();
        vo.title = jd.getTitle();
        vo.department = jd.getDepartment();
        vo.salaryRange = jd.getSalaryRange();
        vo.responsibilities = jd.getResponsibilities();
        vo.requirements = jd.getRequirements();
        vo.keywords = jd.getKeywords();
        vo.rawContent = jd.getRawContent();
        vo.sourceType = jd.getSourceType();
        vo.createTime = jd.getCreateTime();
        vo.updateTime = jd.getUpdateTime();
        return vo;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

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
