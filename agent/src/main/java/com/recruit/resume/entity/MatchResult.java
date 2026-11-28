package com.recruit.resume.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 简历-岗位匹配结果，对应表 match_result。
 * <p>
 * (resume_id, jd_id) 唯一：重复匹配同一组合时覆盖旧结果（upsert），不会产生重复行。
 * 五个维度分数与加权总分均为 0-100；匹配点/不匹配点为换行分隔的文本。
 */
@TableName("match_result")
public class MatchResult {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属用户 */
    private Long userId;

    /** 简历 id */
    private Long resumeId;

    /** 岗位 JD id */
    private Long jdId;

    /** 加权总分 0-100 */
    private BigDecimal totalScore;

    /** 学历匹配度 */
    private BigDecimal educationScore;

    /** 工作经验匹配度 */
    private BigDecimal experienceScore;

    /** 核心技能匹配度 */
    private BigDecimal skillScore;

    /** 岗位职责契合度 */
    private BigDecimal dutyScore;

    /** 任职要求满足度 */
    private BigDecimal requirementScore;

    /** 匹配点（每行一条） */
    private String matchedPoints;

    /** 不匹配点（每行一条） */
    private String unmatchedPoints;

    /** 匹配度说明 */
    private String summary;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public Long getResumeId() { return resumeId; }
    public void setResumeId(Long resumeId) { this.resumeId = resumeId; }

    public Long getJdId() { return jdId; }
    public void setJdId(Long jdId) { this.jdId = jdId; }

    public BigDecimal getTotalScore() { return totalScore; }
    public void setTotalScore(BigDecimal totalScore) { this.totalScore = totalScore; }

    public BigDecimal getEducationScore() { return educationScore; }
    public void setEducationScore(BigDecimal educationScore) { this.educationScore = educationScore; }

    public BigDecimal getExperienceScore() { return experienceScore; }
    public void setExperienceScore(BigDecimal experienceScore) { this.experienceScore = experienceScore; }

    public BigDecimal getSkillScore() { return skillScore; }
    public void setSkillScore(BigDecimal skillScore) { this.skillScore = skillScore; }

    public BigDecimal getDutyScore() { return dutyScore; }
    public void setDutyScore(BigDecimal dutyScore) { this.dutyScore = dutyScore; }

    public BigDecimal getRequirementScore() { return requirementScore; }
    public void setRequirementScore(BigDecimal requirementScore) { this.requirementScore = requirementScore; }

    public String getMatchedPoints() { return matchedPoints; }
    public void setMatchedPoints(String matchedPoints) { this.matchedPoints = matchedPoints; }

    public String getUnmatchedPoints() { return unmatchedPoints; }
    public void setUnmatchedPoints(String unmatchedPoints) { this.unmatchedPoints = unmatchedPoints; }

    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
