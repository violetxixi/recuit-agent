package com.recruit.interview.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * AI 面试场次，对应表 ai_interview。
 * <p>
 * 一份面试邀约最多对应一场 AI 面试（uk_ai_interview_invitation），
 * 候选人通过 {@link #token} 免登录进入面试房间，无需账号密码。
 * <p>
 * 状态流转：
 * <pre>
 * CREATED ──候选人开始──▶ IN_PROGRESS ──答满轮数/提前结束──▶ COMPLETED
 *    │                        │
 *    ├──招聘方取消──▶ CANCELLED └──链接超时──▶ EXPIRED
 *    └──链接超时──▶ EXPIRED
 * </pre>
 * 简历与岗位正文在创建时做快照（resume_text / jd_text），
 * 避免后续简历被修改或删除导致面试内容与评分依据漂移。
 */
@TableName("ai_interview")
public class AiInterview {

    /** 已创建，候选人尚未开始 */
    public static final String STATUS_CREATED = "CREATED";
    /** 面试进行中 */
    public static final String STATUS_IN_PROGRESS = "IN_PROGRESS";
    /** 面试结束且评分完成 */
    public static final String STATUS_COMPLETED = "COMPLETED";
    /** 招聘方取消 */
    public static final String STATUS_CANCELLED = "CANCELLED";
    /** 候选人链接超时 */
    public static final String STATUS_EXPIRED = "EXPIRED";

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 招聘方用户（数据隔离维度） */
    private Long userId;

    /** 来源面试邀约 id */
    private Long invitationId;

    /** 候选人简历 id（快照来源，可为空） */
    private Long resumeId;

    /** 招聘岗位 id（快照来源，可为空） */
    private Long jdId;

    /** 岗位名称（冗余，候选人页面展示） */
    private String jdTitle;

    /** 候选人姓名（冗余，候选人页面展示） */
    private String candidateName;

    /** 候选人邮箱（冗余，仅供招聘方查看） */
    private String candidateEmail;

    /** 候选人免登录访问令牌 */
    private String token;

    /** 状态：见上方常量 */
    private String status;

    /** 固定提问轮数（达到后自动结束并评分） */
    private Integer totalRounds;

    /** 已完成作答的轮数 */
    private Integer answeredRounds;

    /** 当前进行到第几轮（0 表示尚未开始） */
    private Integer currentRound;

    /** 创建时的简历正文快照 */
    private String resumeText;

    /** 创建时的岗位正文快照 */
    private String jdText;

    /** 候选人开始面试时间 */
    private LocalDateTime startedAt;

    /** 面试结束（评分完成）时间 */
    private LocalDateTime finishedAt;

    /** 候选人链接失效时间 */
    private LocalDateTime expireAt;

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

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public Long getInvitationId() { return invitationId; }
    public void setInvitationId(Long invitationId) { this.invitationId = invitationId; }

    public Long getResumeId() { return resumeId; }
    public void setResumeId(Long resumeId) { this.resumeId = resumeId; }

    public Long getJdId() { return jdId; }
    public void setJdId(Long jdId) { this.jdId = jdId; }

    public String getJdTitle() { return jdTitle; }
    public void setJdTitle(String jdTitle) { this.jdTitle = jdTitle; }

    public String getCandidateName() { return candidateName; }
    public void setCandidateName(String candidateName) { this.candidateName = candidateName; }

    public String getCandidateEmail() { return candidateEmail; }
    public void setCandidateEmail(String candidateEmail) { this.candidateEmail = candidateEmail; }

    public String getToken() { return token; }
    public void setToken(String token) { this.token = token; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public Integer getTotalRounds() { return totalRounds; }
    public void setTotalRounds(Integer totalRounds) { this.totalRounds = totalRounds; }

    public Integer getAnsweredRounds() { return answeredRounds; }
    public void setAnsweredRounds(Integer answeredRounds) { this.answeredRounds = answeredRounds; }

    public Integer getCurrentRound() { return currentRound; }
    public void setCurrentRound(Integer currentRound) { this.currentRound = currentRound; }

    public String getResumeText() { return resumeText; }
    public void setResumeText(String resumeText) { this.resumeText = resumeText; }

    public String getJdText() { return jdText; }
    public void setJdText(String jdText) { this.jdText = jdText; }

    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }

    public LocalDateTime getFinishedAt() { return finishedAt; }
    public void setFinishedAt(LocalDateTime finishedAt) { this.finishedAt = finishedAt; }

    public LocalDateTime getExpireAt() { return expireAt; }
    public void setExpireAt(LocalDateTime expireAt) { this.expireAt = expireAt; }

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

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
