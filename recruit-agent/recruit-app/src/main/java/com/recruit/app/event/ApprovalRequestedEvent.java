package com.recruit.app.event;

import java.time.LocalDateTime;

/**
 * 业务提交审批时发布，由审批中心统一建单，避免业务服务与审批服务循环依赖。
 */
public record ApprovalRequestedEvent(String bizType, Long bizId, String title, String riskLevel,
                                     String approvalMode, Long applicantId, LocalDateTime expireTime) {
}
