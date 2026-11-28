package com.recruit.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 面试会议创建/提醒定时任务，对应表 interview_reminder_task（invitation_id 唯一）。
 * <p>
 * 候选人通过邮件确认邀约后立即创建本任务，计划执行时间为「面试开始 - 10 分钟」；
 * 调度器每分钟扫描一次到期任务，正式创建会议并向双方发送提醒。
 * 执行失败时按 1/5/15 分钟退避重试，达到最大次数后置为 FAILED 并等待人工重试。
 */
@TableName("interview_reminder_task")
public class InterviewReminderTask {

    /** 等待执行 */
    public static final String STATUS_WAITING = "WAITING";
    /** 已被某次调度认领，执行中 */
    public static final String STATUS_RUNNING = "RUNNING";
    /** 执行成功 */
    public static final String STATUS_SUCCESS = "SUCCESS";
    /** 重试耗尽，执行失败 */
    public static final String STATUS_FAILED = "FAILED";
    /** 邀约被取消/拒绝/过期，任务无需执行 */
    public static final String STATUS_CANCELLED = "CANCELLED";

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 关联的面试邀约 id */
    private Long invitationId;

    /** 招聘方用户（数据隔离维度） */
    private Long userId;

    /** WAITING / RUNNING / SUCCESS / FAILED / CANCELLED */
    private String status;

    /** 计划执行时间 */
    private LocalDateTime executeAt;

    /** 已重试次数 */
    private Integer retryCount;

    /** 最近一次失败原因 */
    private String lastError;

    /** 任务结束时间（成功/失败/取消） */
    private LocalDateTime executedAt;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getInvitationId() { return invitationId; }
    public void setInvitationId(Long invitationId) { this.invitationId = invitationId; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public LocalDateTime getExecuteAt() { return executeAt; }
    public void setExecuteAt(LocalDateTime executeAt) { this.executeAt = executeAt; }

    public Integer getRetryCount() { return retryCount; }
    public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }

    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }

    public LocalDateTime getExecutedAt() { return executedAt; }
    public void setExecutedAt(LocalDateTime executedAt) { this.executedAt = executedAt; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
