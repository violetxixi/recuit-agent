package com.recruit.interview.ai.dto;

import java.math.BigDecimal;

/**
 * AI 面试评分报告（四维评分 + 文字结论）。
 * <p>
 * 四个维度各 0-25 分，总分为四维之和（0-100）。
 * 模型返回格式非法时会走兜底：总分为 0，summary 保留模型原始返回，避免接口 500。
 */
public class AiInterviewReportVO {

    /** 综合得分（四维之和，0-100） */
    private BigDecimal score;

    /** 专业能力（0-25） */
    private Integer technicalScore;

    /** 项目经验（0-25） */
    private Integer projectScore;

    /** 沟通表达（0-25） */
    private Integer communicationScore;

    /** 岗位匹配（0-25） */
    private Integer fitScore;

    /** 总体评价摘要 */
    private String summary;

    /** 候选人优点 */
    private String strengths;

    /** 风险与不足 */
    private String risks;

    /** 后续建议 */
    private String suggestion;

    public BigDecimal getScore() { return score; }
    public void setScore(BigDecimal score) { this.score = score; }

    public Integer getTechnicalScore() { return technicalScore; }
    public void setTechnicalScore(Integer technicalScore) { this.technicalScore = technicalScore; }

    public Integer getProjectScore() { return projectScore; }
    public void setProjectScore(Integer projectScore) { this.projectScore = projectScore; }

    public Integer getCommunicationScore() { return communicationScore; }
    public void setCommunicationScore(Integer communicationScore) { this.communicationScore = communicationScore; }

    public Integer getFitScore() { return fitScore; }
    public void setFitScore(Integer fitScore) { this.fitScore = fitScore; }

    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }

    public String getStrengths() { return strengths; }
    public void setStrengths(String strengths) { this.strengths = strengths; }

    public String getRisks() { return risks; }
    public void setRisks(String risks) { this.risks = risks; }

    public String getSuggestion() { return suggestion; }
    public void setSuggestion(String suggestion) { this.suggestion = suggestion; }
}
