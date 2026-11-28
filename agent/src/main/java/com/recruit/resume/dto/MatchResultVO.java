package com.recruit.resume.dto;

import com.recruit.resume.entity.MatchResult;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 匹配结果展示对象。
 * <p>
 * 匹配点/不匹配点在数据库中以换行分隔，出参时拆成数组，方便前端直接用列表渲染。
 * 同时冗余 resumeName / jdTitle，列表页无需再逐个查询关联表。
 */
public class MatchResultVO {

    private Long id;
    private Long resumeId;
    private Long jdId;
    private String resumeName;
    private String jdTitle;
    private BigDecimal totalScore;
    private BigDecimal educationScore;
    private BigDecimal experienceScore;
    private BigDecimal skillScore;
    private BigDecimal dutyScore;
    private BigDecimal requirementScore;
    private List<String> matchedPoints;
    private List<String> unmatchedPoints;
    private String summary;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    /** 实体转 VO（resumeName/jdTitle 由调用方补齐） */
    public static MatchResultVO from(MatchResult r) {
        MatchResultVO vo = new MatchResultVO();
        vo.id = r.getId();
        vo.resumeId = r.getResumeId();
        vo.jdId = r.getJdId();
        vo.totalScore = r.getTotalScore();
        vo.educationScore = r.getEducationScore();
        vo.experienceScore = r.getExperienceScore();
        vo.skillScore = r.getSkillScore();
        vo.dutyScore = r.getDutyScore();
        vo.requirementScore = r.getRequirementScore();
        vo.matchedPoints = splitLines(r.getMatchedPoints());
        vo.unmatchedPoints = splitLines(r.getUnmatchedPoints());
        vo.summary = r.getSummary();
        vo.createTime = r.getCreateTime();
        vo.updateTime = r.getUpdateTime();
        return vo;
    }

    private static List<String> splitLines(String text) {
        if (text == null || text.isBlank()) {
            return Collections.emptyList();
        }
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\\r?\\n")) {
            if (!line.isBlank()) {
                lines.add(line.trim());
            }
        }
        return lines;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getResumeId() { return resumeId; }
    public void setResumeId(Long resumeId) { this.resumeId = resumeId; }

    public Long getJdId() { return jdId; }
    public void setJdId(Long jdId) { this.jdId = jdId; }

    public String getResumeName() { return resumeName; }
    public void setResumeName(String resumeName) { this.resumeName = resumeName; }

    public String getJdTitle() { return jdTitle; }
    public void setJdTitle(String jdTitle) { this.jdTitle = jdTitle; }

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

    public List<String> getMatchedPoints() { return matchedPoints; }
    public void setMatchedPoints(List<String> matchedPoints) { this.matchedPoints = matchedPoints; }

    public List<String> getUnmatchedPoints() { return unmatchedPoints; }
    public void setUnmatchedPoints(List<String> unmatchedPoints) { this.unmatchedPoints = unmatchedPoints; }

    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
