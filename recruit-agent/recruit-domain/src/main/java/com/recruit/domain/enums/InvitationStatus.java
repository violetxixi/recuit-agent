package com.recruit.domain.enums;

import java.util.Set;

/**
 * 邀约状态机：DRAFT → PENDING_APPROVAL → APPROVED → SENDING → SENT → REPLIED/BOUNCED/UNSUBSCRIBED
 */
public enum InvitationStatus {
    DRAFT, PENDING_APPROVAL, APPROVED, SENDING, SENT, REPLIED, BOUNCED, UNSUBSCRIBED, FAILED, CANCELED;

    private static final Set<String> SENDABLE = Set.of(APPROVED.name());

    public static boolean sendable(String status) {
        return SENDABLE.contains(status);
    }
}
