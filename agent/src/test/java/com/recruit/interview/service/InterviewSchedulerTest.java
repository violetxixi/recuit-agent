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
import com.recruit.resume.mapper.JobDescriptionMapper;
import jakarta.mail.MessagingException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * InterviewScheduler 单元测试（Mapper / 邮件 / 会议全部 mock）。
 * 覆盖：到期任务建会并提醒、失败按退避重试、重试耗尽置 FAILED、待确认邀约过期。
 */
@ExtendWith(MockitoExtension.class)
class InterviewSchedulerTest {

    private static final Long INVITATION_ID = 9L;
    private static final Long USER_ID = 100L;
    private static final Long JD_ID = 20L;

    @Mock private InterviewInvitationMapper invitationMapper;
    @Mock private InterviewReminderTaskMapper taskMapper;
    @Mock private MeetingProvider meetingProvider;
    @Mock private InterviewMailService mailService;
    @Mock private InterviewLogService logService;
    @Mock private JobDescriptionMapper jobMapper;

    private InterviewProperties properties;
    private InterviewScheduler scheduler;

    @BeforeEach
    void setUp() {
        properties = new InterviewProperties();
        scheduler = new InterviewScheduler(invitationMapper, taskMapper, properties,
                meetingProvider, mailService, logService, jobMapper);
    }

    @Test
    void processDueTasks_createsMeetingAndSendsReminders() throws Exception {
        InterviewReminderTask task = dueTask(0);
        InterviewInvitation invitation = confirmedInvitation();

        when(taskMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of(task));
        // 认领任务与结束任务都是状态条件更新
        when(taskMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);
        when(invitationMapper.selectById(INVITATION_ID)).thenReturn(invitation);
        when(invitationMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);

        scheduler.processDueTasks();

        assertThat(invitation.getStatus()).isEqualTo(InterviewInvitation.STATUS_MEETING_CREATED);
        assertThat(invitation.getMeetingCreatedAt()).isNotNull();
        verify(meetingProvider).ensureMeetingReady(any(), any(), any());
        verify(mailService, times(2)).sendReminder(any(InterviewInvitation.class), anyBoolean());
        verify(logService).record(eq(INVITATION_ID), isNull(),
                eq(InterviewOperationLog.ACTION_MEETING_CREATED), anyString());
        verify(logService).record(eq(INVITATION_ID), isNull(),
                eq(InterviewOperationLog.ACTION_REMINDER_SENT), anyString());
    }

    @Test
    void processDueTasks_mailFailure_schedulesRetry() throws Exception {
        InterviewReminderTask task = dueTask(0);
        InterviewInvitation invitation = confirmedInvitation();

        when(taskMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of(task));
        when(taskMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);
        when(invitationMapper.selectById(INVITATION_ID)).thenReturn(invitation);
        when(invitationMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);
        doThrow(new MessagingException("smtp boom")).when(mailService)
                .sendReminder(any(InterviewInvitation.class), anyBoolean());

        scheduler.processDueTasks();

        assertThat(task.getStatus()).isEqualTo(InterviewReminderTask.STATUS_WAITING);
        assertThat(task.getRetryCount()).isEqualTo(1);
        assertThat(task.getExecuteAt()).isAfter(LocalDateTime.now().plusSeconds(30));
        verify(taskMapper).updateById(task);
        verify(logService).record(eq(INVITATION_ID), isNull(),
                eq(InterviewOperationLog.ACTION_RETRY), anyString());
    }

    @Test
    void processDueTasks_retryExhausted_marksFailed() throws Exception {
        // 已失败 2 次，本次是第 3 次（达到 maxRetry 默认值 3）
        InterviewReminderTask task = dueTask(2);
        InterviewInvitation invitation = confirmedInvitation();

        when(taskMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of(task));
        when(taskMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);
        when(invitationMapper.selectById(INVITATION_ID)).thenReturn(invitation);
        // 会议状态更新返回 0，模拟建会更新未生效，此时邀约仍为 CONFIRMED
        when(invitationMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(0);
        doThrow(new MessagingException("smtp boom")).when(mailService)
                .sendReminder(any(InterviewInvitation.class), anyBoolean());

        scheduler.processDueTasks();

        assertThat(task.getStatus()).isEqualTo(InterviewReminderTask.STATUS_FAILED);
        assertThat(task.getRetryCount()).isEqualTo(3);
        assertThat(task.getExecutedAt()).isNotNull();
        verify(taskMapper).updateById(task);
        // 重试耗尽后邀约标记 FAILED，等待人工重试
        verify(invitationMapper, times(2)).update(isNull(), any(UpdateWrapper.class));
        verify(logService).record(eq(INVITATION_ID), isNull(),
                eq(InterviewOperationLog.ACTION_FAILED), anyString());
    }

    @Test
    void processDueTasks_cancelledInvitation_cancelsTask() throws Exception {
        InterviewReminderTask task = dueTask(0);
        InterviewInvitation invitation = confirmedInvitation();
        invitation.setStatus(InterviewInvitation.STATUS_CANCELLED);

        when(taskMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of(task));
        when(taskMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);
        when(invitationMapper.selectById(INVITATION_ID)).thenReturn(invitation);

        scheduler.processDueTasks();

        assertThat(task.getStatus()).isEqualTo(InterviewReminderTask.STATUS_CANCELLED);
        verify(mailService, never()).sendReminder(any(InterviewInvitation.class), anyBoolean());
    }

    @Test
    void expireOverdueInvitations_marksExpired() {
        InterviewInvitation invitation = confirmedInvitation();
        invitation.setStatus(InterviewInvitation.STATUS_PENDING_CONFIRM);
        invitation.setCreateTime(LocalDateTime.now().minusHours(properties.getConfirmTokenTtlHours() + 1));

        when(invitationMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of(invitation));
        when(invitationMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);

        scheduler.expireOverdueInvitations();

        verify(logService).record(eq(INVITATION_ID), eq(USER_ID),
                eq(InterviewOperationLog.ACTION_EXPIRED), anyString());
    }

    // ==================== 辅助 ====================

    private InterviewReminderTask dueTask(int retryCount) {
        InterviewReminderTask task = new InterviewReminderTask();
        task.setId(1L);
        task.setInvitationId(INVITATION_ID);
        task.setUserId(USER_ID);
        task.setStatus(InterviewReminderTask.STATUS_WAITING);
        task.setExecuteAt(LocalDateTime.now().minusMinutes(1));
        task.setRetryCount(retryCount);
        task.setCreateTime(LocalDateTime.now().minusHours(1));
        task.setUpdateTime(LocalDateTime.now().minusHours(1));
        return task;
    }

    private InterviewInvitation confirmedInvitation() {
        InterviewInvitation invitation = new InterviewInvitation();
        invitation.setId(INVITATION_ID);
        invitation.setUserId(USER_ID);
        invitation.setJdId(JD_ID);
        invitation.setStatus(InterviewInvitation.STATUS_CONFIRMED);
        invitation.setScheduledStart(LocalDateTime.now().plusMinutes(5));
        invitation.setScheduledEnd(LocalDateTime.now().plusMinutes(65));
        invitation.setMeetingUrl("https://meet.jit.si/room-1");
        invitation.setMeetingCode("room-1");
        invitation.setCandidateEmail("candidate@example.com");
        invitation.setInterviewerEmail("hr@example.com");
        return invitation;
    }
}
