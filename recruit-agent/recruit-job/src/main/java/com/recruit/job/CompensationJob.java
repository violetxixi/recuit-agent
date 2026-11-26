package com.recruit.job;

import com.recruit.app.service.ApprovalService;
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
    private final ApprovalService approvalService;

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
            int toolExpired = toolInvocationService.expireDue();
            if (toolExpired > 0) {
                log.info("工具审批超时 {} 条", toolExpired);
            }
        } catch (Exception e) {
            log.warn("工具审批超时任务失败: {}", e.getMessage());
        }
        try {
            int approvalExpired = approvalService.expireDue();
            if (approvalExpired > 0) {
                log.info("统一审批超时 {} 条", approvalExpired);
            }
        } catch (Exception e) {
            log.warn("统一审批超时任务失败: {}", e.getMessage());
        }
    }
}
