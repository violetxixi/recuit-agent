package com.recruit.domain.enums;

/**
 * 审批单状态。
 */
public enum ApprovalStatus {
    PENDING,
    APPROVED,
    REJECTED,
    EXPIRED,
    CANCELED;

    public static boolean pending(String status) {
        return PENDING.name().equals(status);
    }
}
