package com.recruit.interview.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 面试邀约返回结构（列表 / 详情共用）。
 * <p>
 * slots 为解析后的候选时间段；resumeName / jdTitle 为关联查询补齐的展示字段。
 */
public class InterviewInvitationVO {

    private Long id;
    private Long resumeId;
    private Long jdId;
    private Long matchId;
    private Long agentModelId;

    /** 简历姓名（关联补齐） */
    private String resumeName;
    /** 岗位名称（关联补齐） */
    private String jdTitle;

    private String candidateName;
    private String candidateEmail;
    private String interviewerEmail;

    /** 面试方式：ONLINE 视频 / ONSITE 现场 */
    private String interviewMode;
    /** 现场面试地点（ONLINE 为空） */
    private String location;
    /** 给候选人的补充说明 */
    private String note;
    /** 候选人确认截止时间 */
    private LocalDateTime expireAt;

    /** Agent 综合评分 */
    private BigDecimal score;

    /** PENDING_CONFIRM / CONFIRMED / MEETING_CREATED / REJECTED / EXPIRED / CANCELLED / FAILED */
    private String status;

    /** 候选时间段 */
    private List<InterviewSlot> slots;

    /** 候选人选择的时间段下标 */
    private Integer confirmedSlot;

    private LocalDateTime scheduledStart;
    private LocalDateTime scheduledEnd;

    /** 预生成的视频会议链接 */
    private String meetingUrl;
    private String meetingCode;
    private LocalDateTime meetingCreatedAt;

    private LocalDateTime inviteSentAt;
    private LocalDateTime confirmedAt;
    private LocalDateTime rejectedAt;
    private LocalDateTime cancelledAt;

    /** 最近一次失败原因 */
    private String lastError;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getResumeId() { return resumeId; }
    public void setResumeId(Long resumeId) { this.resumeId = resumeId; }

    public Long getJdId() { return jdId; }
    public void setJdId(Long jdId) { this.jdId = jdId; }

    public Long getMatchId() { return matchId; }
    public void setMatchId(Long matchId) { this.matchId = matchId; }

    public Long getAgentModelId() { return agentModelId; }
    public void setAgentModelId(Long agentModelId) { this.agentModelId = agentModelId; }

    public String getResumeName() { return resumeName; }
    public void setResumeName(String resumeName) { this.resumeName = resumeName; }

    public String getJdTitle() { return jdTitle; }
    public void setJdTitle(String jdTitle) { this.jdTitle = jdTitle; }

    public String getCandidateName() { return candidateName; }
    public void setCandidateName(String candidateName) { this.candidateName = candidateName; }

    public String getCandidateEmail() { return candidateEmail; }
    public void setCandidateEmail(String candidateEmail) { this.candidateEmail = candidateEmail; }

    public String getInterviewerEmail() { return interviewerEmail; }
    public void setInterviewerEmail(String interviewerEmail) { this.interviewerEmail = interviewerEmail; }

    public String getInterviewMode() { return interviewMode; }
    public void setInterviewMode(String interviewMode) { this.interviewMode = interviewMode; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }

    public LocalDateTime getExpireAt() { return expireAt; }
    public void setExpireAt(LocalDateTime expireAt) { this.expireAt = expireAt; }

    public BigDecimal getScore() { return score; }
    public void setScore(BigDecimal score) { this.score = score; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public List<InterviewSlot> getSlots() { return slots; }
    public void setSlots(List<InterviewSlot> slots) { this.slots = slots; }

    public Integer getConfirmedSlot() { return confirmedSlot; }
    public void setConfirmedSlot(Integer confirmedSlot) { this.confirmedSlot = confirmedSlot; }

    public LocalDateTime getScheduledStart() { return scheduledStart; }
    public void setScheduledStart(LocalDateTime scheduledStart) { this.scheduledStart = scheduledStart; }

    public LocalDateTime getScheduledEnd() { return scheduledEnd; }
    public void setScheduledEnd(LocalDateTime scheduledEnd) { this.scheduledEnd = scheduledEnd; }

    public String getMeetingUrl() { return meetingUrl; }
    public void setMeetingUrl(String meetingUrl) { this.meetingUrl = meetingUrl; }

    public String getMeetingCode() { return meetingCode; }
    public void setMeetingCode(String meetingCode) { this.meetingCode = meetingCode; }

    public LocalDateTime getMeetingCreatedAt() { return meetingCreatedAt; }
    public void setMeetingCreatedAt(LocalDateTime meetingCreatedAt) { this.meetingCreatedAt = meetingCreatedAt; }

    public LocalDateTime getInviteSentAt() { return inviteSentAt; }
    public void setInviteSentAt(LocalDateTime inviteSentAt) { this.inviteSentAt = inviteSentAt; }

    public LocalDateTime getConfirmedAt() { return confirmedAt; }
    public void setConfirmedAt(LocalDateTime confirmedAt) { this.confirmedAt = confirmedAt; }

    public LocalDateTime getRejectedAt() { return rejectedAt; }
    public void setRejectedAt(LocalDateTime rejectedAt) { this.rejectedAt = rejectedAt; }

    public LocalDateTime getCancelledAt() { return cancelledAt; }
    public void setCancelledAt(LocalDateTime cancelledAt) { this.cancelledAt = cancelledAt; }

    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
