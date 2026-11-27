package com.recruit.job;

import com.recruit.app.service.InvitationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 日历双向同步：定时拉取外部事件状态并回写邀约（P1 FR-INVITE-05）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CalendarSyncJob {

    private final InvitationService invitationService;

    @Scheduled(fixedDelay = 600_000L, initialDelay = 120_000L)
    public void sync() {
        try {
            int changed = invitationService.syncCalendarStatuses();
            if (changed > 0) {
                log.info("日历状态同步更新 {} 条邀约", changed);
            }
        } catch (Exception e) {
            log.warn("日历状态同步任务失败: {}", e.getMessage());
        }
    }
}
