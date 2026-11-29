package com.recruit.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * AI 面试邀约，对应表 interview_invitation。
 * <p>
 * 同一份简历 + 同一个岗位只允许一条邀约（uk_invitation_resume_jd），
 * 自动触发时若已存在则直接跳过，不会重复发信。
 * <p>
 * 状态流转：
 * <pre>
 * PENDING_CONFIRM ──确认──▶ CONFIRMED ──开始前10分钟──▶ MEETING_CREATED
 *        │                    │
 *        ├──拒绝──▶ REJECTED   └──取消──▶ CANCELLED
 *        ├──超时未确认──▶ EXPIRED
 *        └──会议创建/提醒重试耗尽──▶ FAILED（可人工重试回 CONFIRMED）
 * </pre>
 * 会议链接在「创建邀约」时即预生成（{@code meetingUrl}），
 * 正式创建只发生在开始前 10 分钟的定时任务里（写入 {@code meetingCreatedAt}）。
 */
@TableName("interview_invitation")
public class InterviewInvitation {

    /** 待候选人确认 */
    public static final String STATUS_PENDING_CONFIRM = "PENDING_CONFIRM";
    /** 候选人已确认时间段（已生成定时任务） */
    public static final String STATUS_CONFIRMED = "CONFIRMED";
    /** 会议已正式创建并已发送提醒 */
    public static final String STATUS_MEETING_CREATED = "MEETING_CREATED";
    /** 候选人拒绝 */
    public static final String STATUS_REJECTED = "REJECTED";
    /** 确认链接超时过期 */
    public static final String STATUS_EXPIRED = "EXPIRED";
    /** 招聘方取消 */
    public static final String STATUS_CANCELLED = "CANCELLED";
    /** 会议创建/提醒发送失败且重试耗尽 */
    public static final String STATUS_FAILED = "FAILED";

    /** 线上面试（视频会议） */
    public static final String MODE_ONLINE = "ONLINE";
    /** 线下面试（现场） */
    public static final String MODE_ONSITE = "ONSITE";

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 招聘方用户（数据隔离维度） */
    private Long userId;

    /** 候选人简历 id */
    private Long resumeId;

    /** 招聘岗位 id */
    private Long jdId;

    /** 岗位名称（非 DB 字段，发邮件/列表展示时动态填充） */
    @TableField(exist = false)
    private String jdTitle;

    /** 触发本次邀约的匹配结果 id */
    private Long matchId;

    /** Agent 判定所用模型 id（无可用模型时为空） */
    private Long agentModelId;

    /** 候选人姓名（冗余存储，便于邮件与列表展示） */
    private String candidateName;

    /** 候选人邮箱（取自简历，邮件发送目标） */
    private String candidateEmail;

    /** 面试官邮箱（招聘方默认绑定邮箱，用于会议提醒） */
    private String interviewerEmail;

    /** 面试方式：ONLINE 视频 / ONSITE 现场 */
    private String interviewMode;

    /** 现场面试地点（ONLINE 时为空） */
    private String location;

    /** 给候选人的补充说明（面试须知、联系人等） */
    private String note;

    /** 候选人确认截止时间（为空时按 create_time + TTL 计算） */
    private LocalDateTime expireAt;

    /** Agent 综合评分 */
    private BigDecimal score;

    /** 状态：见上方常量 */
    private String status;

    /** 邮件确认/拒绝链接中的一次性令牌 */
    private String token;

    /** 候选时间段 JSON 数组 */
    private String slotsJson;

    /** 候选人选择的时间段下标（0 开始） */
    private Integer confirmedSlot;

    /** 确认后的面试开始时间 */
    private LocalDateTime scheduledStart;

    /** 确认后的面试结束时间 */
    private LocalDateTime scheduledEnd;

    /** 视频会议链接（邀约时预生成） */
    private String meetingUrl;

    /** 视频会议室编码 */
    private String meetingCode;

    /** 会议正式创建时间 */
    private LocalDateTime meetingCreatedAt;

    /** 最近一次邀约邮件发送成功时间 */
    private LocalDateTime inviteSentAt;

    /** 候选人确认时间 */
    private LocalDateTime confirmedAt;

    /** 候选人拒绝时间 */
    private LocalDateTime rejectedAt;

    /** 招聘方取消时间 */
    private LocalDateTime cancelledAt;

    /** 最近一次失败原因 */
    private String lastError;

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

    public String getJdTitle() { return jdTitle; }
    public void setJdTitle(String jdTitle) { this.jdTitle = jdTitle; }

    public Long getMatchId() { return matchId; }
    public void setMatchId(Long matchId) { this.matchId = matchId; }

    public Long getAgentModelId() { return agentModelId; }
    public void setAgentModelId(Long agentModelId) { this.agentModelId = agentModelId; }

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

    public String getToken() { return token; }
    public void setToken(String token) { this.token = token; }

    public String getSlotsJson() { return slotsJson; }
    public void setSlotsJson(String slotsJson) { this.slotsJson = slotsJson; }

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
