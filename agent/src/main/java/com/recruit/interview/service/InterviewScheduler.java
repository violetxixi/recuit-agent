package com.recruit.interview.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.recruit.interview.config.InterviewProperties;
import com.recruit.interview.entity.InterviewInvitation;
import com.recruit.interview.entity.InterviewOperationLog;
import com.recruit.interview.entity.InterviewReminderTask;
import com.recruit.interview.mapper.InterviewInvitationMapper;
import com.recruit.interview.mapper.InterviewReminderTaskMapper;
import com.recruit.interview.meeting.MeetingProvider;
import com.recruit.resume.entity.JobDescription;
import com.recruit.resume.mapper.JobDescriptionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 面试邀约定时调度器（每分钟执行一次）。
 * <p>
 * 职责：
 * <ol>
 *   <li><b>过期处理</b>：待确认邀约超过 token 有效期 → 置为 EXPIRED；</li>
 *   <li><b>会议创建</b>：到期的提醒任务（面试开始前 10 分钟）→ 正式创建会议、邀约置为 MEETING_CREATED；</li>
 *   <li><b>会议提醒</b>：向候选人与面试官分别发送提醒邮件；</li>
 *   <li><b>异常重试</b>：失败按 1/5/15 分钟退避，达到 maxRetry 后任务 FAILED、邀约 FAILED（可人工重试）；</li>
 *   <li><b>僵尸任务恢复</b>：RUNNING 超过 5 分钟的任务重置为 WAITING，避免进程中断后任务卡死。</li>
 * </ol>
 * 任务认领采用「状态条件更新」实现轻量并发控制：只有把 WAITING 改成 RUNNING 成功的那次调度才会执行。
 */
@Component
public class InterviewScheduler {

    private static final Logger log = LoggerFactory.getLogger(InterviewScheduler.class);

    /** 单轮最多处理的到期任务数 */
    private static final int TASK_BATCH_SIZE = 20;
    /** 单轮最多处理的过期邀约数 */
    private static final int EXPIRE_BATCH_SIZE = 50;
    /** RUNNING 任务超过该分钟数视为僵尸任务 */
    private static final int STALE_RUNNING_MINUTES = 5;
    /** last_error 列长度上限 */
    private static final int MAX_ERROR_LENGTH = 500;

    private final InterviewInvitationMapper invitationMapper;
    private final InterviewReminderTaskMapper taskMapper;
    private final InterviewProperties properties;
    private final MeetingProvider meetingProvider;
    private final InterviewMailService mailService;
    private final InterviewLogService logService;
    private final JobDescriptionMapper jobMapper;

    public InterviewScheduler(InterviewInvitationMapper invitationMapper,
                              InterviewReminderTaskMapper taskMapper,
                              InterviewProperties properties,
                              MeetingProvider meetingProvider,
                              InterviewMailService mailService,
                              InterviewLogService logService,
                              JobDescriptionMapper jobMapper) {
        this.invitationMapper = invitationMapper;
        this.taskMapper = taskMapper;
        this.properties = properties;
        this.meetingProvider = meetingProvider;
        this.mailService = mailService;
        this.logService = logService;
        this.jobMapper = jobMapper;
    }

    /** 每 60 秒执行一轮；启动后延迟 30 秒，给应用初始化留出时间 */
    @Scheduled(initialDelay = 30_000L, fixedDelay = 60_000L)
    public void tick() {
        try {
            expireOverdueInvitations();
        } catch (Exception e) {
            log.warn("处理过期面试邀约失败: {}", e.getMessage());
        }
        try {
            resetStaleRunningTasks();
        } catch (Exception e) {
            log.warn("恢复僵尸提醒任务失败: {}", e.getMessage());
        }
        try {
            processDueTasks();
        } catch (Exception e) {
            log.warn("处理到期面试提醒任务失败: {}", e.getMessage());
        }
    }

    /** 待确认邀约超过确认截止时间 → EXPIRED（expire_at 为空时回退 create_time + TTL） */
    public void expireOverdueInvitations() {
        LocalDateTime now = LocalDateTime.now();
        long ttlHours = Math.max(properties.getConfirmTokenTtlHours(), 1);
        List<InterviewInvitation> pending = invitationMapper.selectList(new QueryWrapper<InterviewInvitation>()
                .eq("status", InterviewInvitation.STATUS_PENDING_CONFIRM)
                .orderByAsc("create_time")
                .last("limit " + EXPIRE_BATCH_SIZE));
        for (InterviewInvitation invitation : pending) {
            LocalDateTime expireAt = invitation.getExpireAt() != null
                    ? invitation.getExpireAt()
                    : (invitation.getCreateTime() == null ? null : invitation.getCreateTime().plusHours(ttlHours));
            if (expireAt == null || !expireAt.isBefore(now)) {
                continue;
            }
            UpdateWrapper<InterviewInvitation> update = new UpdateWrapper<>();
            update.eq("id", invitation.getId())
                    .eq("status", InterviewInvitation.STATUS_PENDING_CONFIRM)
                    .set("status", InterviewInvitation.STATUS_EXPIRED)
                    .set("update_time", now);
            if (invitationMapper.update(null, update) > 0) {
                logService.record(invitation.getId(), invitation.getUserId(),
                        InterviewOperationLog.ACTION_EXPIRED, "确认链接超过有效期，邀约自动过期");
                log.info("面试邀约已过期 invitationId={}", invitation.getId());
            }
        }
    }

    /** RUNNING 超时的任务重置为 WAITING（进程崩溃/重启导致的任务卡死） */
    public void resetStaleRunningTasks() {
        LocalDateTime now = LocalDateTime.now();
        UpdateWrapper<InterviewReminderTask> update = new UpdateWrapper<>();
        update.eq("status", InterviewReminderTask.STATUS_RUNNING)
                .lt("update_time", now.minusMinutes(STALE_RUNNING_MINUTES))
                .set("status", InterviewReminderTask.STATUS_WAITING)
                .set("update_time", now);
        int rows = taskMapper.update(null, update);
        if (rows > 0) {
            log.warn("已重置 {} 个僵尸面试提醒任务", rows);
        }
    }

    /** 扫描并处理到期任务 */
    public void processDueTasks() {
        LocalDateTime now = LocalDateTime.now();
        List<InterviewReminderTask> tasks = taskMapper.selectList(new QueryWrapper<InterviewReminderTask>()
                .eq("status", InterviewReminderTask.STATUS_WAITING)
                .le("execute_at", now)
                .orderByAsc("execute_at")
                .last("limit " + TASK_BATCH_SIZE));
        for (InterviewReminderTask task : tasks) {
            try {
                processTask(task);
            } catch (Exception e) {
                log.error("处理面试提醒任务异常 taskId={}", task.getId(), e);
            }
        }
    }

    /**
     * 处理单个任务：认领 → 创建会议（如需）→ 发送提醒 → 成功/失败重试。
     */
    private void processTask(InterviewReminderTask task) {
        LocalDateTime now = LocalDateTime.now();
        if (!claim(task, now)) {
            // 已被其他调度实例认领
            return;
        }
        InterviewInvitation invitation = null;
        try {
            invitation = invitationMapper.selectById(task.getInvitationId());
            if (invitation == null) {
                finishTask(task, InterviewReminderTask.STATUS_SUCCESS, "邀约不存在，任务终止", now);
                return;
            }
            fillJdTitle(invitation);

            String status = invitation.getStatus();
            if (InterviewInvitation.STATUS_REJECTED.equals(status)
                    || InterviewInvitation.STATUS_CANCELLED.equals(status)
                    || InterviewInvitation.STATUS_EXPIRED.equals(status)
                    || InterviewInvitation.STATUS_FAILED.equals(status)) {
                finishTask(task, InterviewReminderTask.STATUS_CANCELLED,
                        "邀约状态为 " + status + "，任务终止", now);
                return;
            }
            if (InterviewInvitation.STATUS_PENDING_CONFIRM.equals(status)) {
                finishTask(task, InterviewReminderTask.STATUS_CANCELLED, "邀约尚未确认，任务终止", now);
                return;
            }
            if (invitation.getScheduledStart() == null) {
                throw new IllegalStateException("面试时间缺失");
            }

            // 仅线上面试需要「开始前 10 分钟正式创建会议」；现场面试直接发提醒
            if (InterviewInvitation.STATUS_CONFIRMED.equals(status) && isOnline(invitation)) {
                meetingProvider.ensureMeetingReady(invitation.getMeetingCode(),
                        invitation.getScheduledStart(), invitation.getScheduledEnd());
                UpdateWrapper<InterviewInvitation> update = new UpdateWrapper<>();
                update.eq("id", invitation.getId())
                        .eq("status", InterviewInvitation.STATUS_CONFIRMED)
                        .set("status", InterviewInvitation.STATUS_MEETING_CREATED)
                        .set("meeting_created_at", now)
                        .set("last_error", null)
                        .set("update_time", now);
                if (invitationMapper.update(null, update) > 0) {
                    invitation.setStatus(InterviewInvitation.STATUS_MEETING_CREATED);
                    invitation.setMeetingCreatedAt(now);
                    logService.record(invitation.getId(), null,
                            InterviewOperationLog.ACTION_MEETING_CREATED,
                            "面试开始前 " + properties.getMeetingAdvanceMinutes() + " 分钟，会议已正式创建："
                                    + invitation.getMeetingUrl());
                }
            }

            // CONFIRMED 的建会与提醒放在同一轮；MEETING_CREATED 的重试只补发提醒
            sendReminders(invitation);
            finishTask(task, InterviewReminderTask.STATUS_SUCCESS, null, now);
        } catch (Exception e) {
            handleFailure(task, invitation, e);
        }
    }

    /** 向候选人与面试官发送会议提醒；任一失败则整体抛异常进入重试（已发送方可能收到重复提醒，可接受） */
    private void sendReminders(InterviewInvitation invitation) {
        List<String> sent = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        if (!isBlank(invitation.getCandidateEmail())) {
            try {
                mailService.sendReminder(invitation, true);
                sent.add("候选人");
            } catch (Exception e) {
                errors.add("候选人提醒发送失败：" + e.getMessage());
            }
        }
        if (!isBlank(invitation.getInterviewerEmail())) {
            try {
                mailService.sendReminder(invitation, false);
                sent.add("面试官");
            } catch (Exception e) {
                errors.add("面试官提醒发送失败：" + e.getMessage());
            }
        }
        if (!errors.isEmpty()) {
            throw new IllegalStateException(String.join("；", errors));
        }
        if (sent.isEmpty()) {
            log.warn("面试提醒跳过：候选人与面试官邮箱均为空 invitationId={}", invitation.getId());
            return;
        }
        logService.record(invitation.getId(), null, InterviewOperationLog.ACTION_REMINDER_SENT,
                "已向" + String.join("、", sent) + "发送会议提醒：" + invitation.getScheduledStart());
    }

    /** 认领任务：只有把 WAITING 改成 RUNNING 成功才执行 */
    private boolean claim(InterviewReminderTask task, LocalDateTime now) {
        UpdateWrapper<InterviewReminderTask> update = new UpdateWrapper<>();
        update.eq("id", task.getId())
                .eq("status", InterviewReminderTask.STATUS_WAITING)
                .set("status", InterviewReminderTask.STATUS_RUNNING)
                .set("update_time", now);
        return taskMapper.update(null, update) > 0;
    }

    /** 任务结束（成功/取消），last_error 置空 */
    private void finishTask(InterviewReminderTask task, String status, String error, LocalDateTime now) {
        UpdateWrapper<InterviewReminderTask> update = new UpdateWrapper<>();
        update.eq("id", task.getId())
                .set("status", status)
                .set("executed_at", now)
                .set("update_time", now)
                .set("last_error", error);
        taskMapper.update(null, update);
        task.setStatus(status);
        task.setExecutedAt(now);
        task.setLastError(error);
    }

    /** 失败处理：未达上限则按退避间隔重新排队，达到上限则任务/邀约置 FAILED */
    private void handleFailure(InterviewReminderTask task, InterviewInvitation invitation, Exception e) {
        LocalDateTime now = LocalDateTime.now();
        int retry = nz(task.getRetryCount()) + 1;
        int maxRetry = Math.max(properties.getMaxRetry(), 1);
        String message = truncate(e.getMessage());

        task.setRetryCount(retry);
        task.setLastError(message);
        task.setUpdateTime(now);

        if (retry >= maxRetry) {
            task.setStatus(InterviewReminderTask.STATUS_FAILED);
            task.setExecutedAt(now);
            taskMapper.updateById(task);

            // 会议尚未正式创建时，邀约同步标记 FAILED，等待人工重试；已建会时仅记录错误便于排查
            if (invitation != null) {
                UpdateWrapper<InterviewInvitation> update = new UpdateWrapper<>();
                update.eq("id", invitation.getId())
                        .set("last_error", message)
                        .set("update_time", now);
                if (InterviewInvitation.STATUS_CONFIRMED.equals(invitation.getStatus())) {
                    update.eq("status", InterviewInvitation.STATUS_CONFIRMED)
                            .set("status", InterviewInvitation.STATUS_FAILED);
                }
                invitationMapper.update(null, update);
            }
            logService.record(task.getInvitationId(), null, InterviewOperationLog.ACTION_FAILED,
                    "会议创建/提醒发送失败（已重试 " + retry + " 次）：" + message);
            log.error("面试提醒任务失败 taskId={}, invitationId={}, error={}",
                    task.getId(), task.getInvitationId(), message);
            return;
        }

        int backoff = backoffMinutes(retry);
        task.setStatus(InterviewReminderTask.STATUS_WAITING);
        task.setExecuteAt(now.plusMinutes(backoff));
        taskMapper.updateById(task);
        logService.record(task.getInvitationId(), null, InterviewOperationLog.ACTION_RETRY,
                "第 " + retry + " 次执行失败，" + backoff + " 分钟后重试：" + message);
        log.warn("面试提醒任务第 {} 次失败，{} 分钟后重试 taskId={}, error={}",
                retry, backoff, task.getId(), message);
    }

    /** 取第 retry 次失败对应的退避分钟数（列表不足时取最后一个） */
    private int backoffMinutes(int retry) {
        List<Integer> backoffs = properties.getRetryBackoffMinutes();
        if (backoffs == null || backoffs.isEmpty()) {
            return 1;
        }
        int index = Math.min(Math.max(retry - 1, 0), backoffs.size() - 1);
        Integer minutes = backoffs.get(index);
        return minutes == null || minutes < 0 ? 1 : minutes;
    }

    /** 历史数据 interview_mode 为空时按线上面试处理 */
    private boolean isOnline(InterviewInvitation invitation) {
        return invitation.getInterviewMode() == null || invitation.getInterviewMode().isBlank()
                || InterviewInvitation.MODE_ONLINE.equals(invitation.getInterviewMode());
    }

    /** 补充岗位名称，供提醒邮件展示（jdTitle 为非 DB 字段） */
    private void fillJdTitle(InterviewInvitation invitation) {
        if (invitation.getJdId() == null || invitation.getJdTitle() != null) {
            return;
        }
        try {
            JobDescription jd = jobMapper.selectById(invitation.getJdId());
            if (jd != null) {
                invitation.setJdTitle(jd.getTitle());
            }
        } catch (Exception e) {
            log.warn("查询岗位名称失败 jdId={}, error={}", invitation.getJdId(), e.getMessage());
        }
    }

    private String truncate(String value) {
        if (value == null || value.isBlank()) {
            return "未知错误";
        }
        return value.length() <= MAX_ERROR_LENGTH ? value : value.substring(0, MAX_ERROR_LENGTH);
    }

    private int nz(Integer value) {
        return value == null ? 0 : value;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
