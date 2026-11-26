package com.recruit.job;

import com.recruit.app.service.InvitationService;
import com.recruit.app.service.ToolInvocationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 邀约失败重试与工具审批超时处理。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CompensationJob {

    private final InvitationService invitationService;
    private final ToolInvocationService toolInvocationService;

    @Scheduled(fixedDelay = 60_000L, initialDelay = 30_000L)
    public void retryInvitations() {
        try {
            int sent = invitationService.retryDue();
            if (sent > 0) {
                log.info("邀约重试成功 {} 封", sent);
            }
        } catch (Exception e) {
            log.warn("邀约重试任务失败: {}", e.getMessage());
        }
    }

    @Scheduled(fixedDelay = 300_000L, initialDelay = 60_000L)
    public void expireApprovals() {
        try {
            int expired = toolInvocationService.expireDue();
            if (expired > 0) {
                log.info("工具审批超时 {} 条", expired);
            }
        } catch (Exception e) {
            log.warn("审批超时任务失败: {}", e.getMessage());
        }
    }
}
