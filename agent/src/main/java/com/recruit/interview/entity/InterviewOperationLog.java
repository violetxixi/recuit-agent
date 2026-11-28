package com.recruit.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 面试邀约操作日志，对应表 interview_operation_log。
 * <p>
 * 记录全链路关键动作，保证流程可追溯：创建、发送、确认、拒绝、建会、提醒、重试、失败、取消、过期。
 * 日志写入失败只打印告警，绝不影响主流程。
 */
@TableName("interview_operation_log")
public class InterviewOperationLog {

    /** 邀约创建 */
    public static final String ACTION_CREATED = "INVITE_CREATED";
    /** 邀约邮件首次发送成功 */
    public static final String ACTION_SENT = "INVITE_SENT";
    /** 邀约邮件重新发送 */
    public static final String ACTION_RESENT = "INVITE_RESENT";
    /** 候选人确认 */
    public static final String ACTION_CONFIRMED = "CONFIRMED";
    /** 候选人拒绝 */
    public static final String ACTION_REJECTED = "REJECTED";
    /** 会议正式创建 */
    public static final String ACTION_MEETING_CREATED = "MEETING_CREATED";
    /** 会议提醒已发送 */
    public static final String ACTION_REMINDER_SENT = "REMINDER_SENT";
    /** 失败后进入重试 */
    public static final String ACTION_RETRY = "RETRY";
    /** 重试耗尽或发送失败 */
    public static final String ACTION_FAILED = "FAILED";
    /** 招聘方取消 */
    public static final String ACTION_CANCELLED = "CANCELLED";
    /** 确认链接过期 */
    public static final String ACTION_EXPIRED = "EXPIRED";

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 关联的面试邀约 id */
    private Long invitationId;

    /** 操作人用户 id（系统定时任务为空） */
    private Long userId;

    /** 动作编码：见上方常量 */
    private String action;

    /** 操作详情 */
    private String detail;

    private LocalDateTime createTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getInvitationId() { return invitationId; }
    public void setInvitationId(Long invitationId) { this.invitationId = invitationId; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }

    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
}
