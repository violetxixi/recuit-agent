package com.recruit.domain.dto;

import java.time.LocalDateTime;

/**
 * 审计导出与告警 DTO。
 */
public final class AuditDtos {

    private AuditDtos() {
    }

    public record ExportRequest(String reason, String format, String eventType,
                                Long operatorId, String startTime, String endTime) {
    }

    public record ExportApprovalRequest(String action, String comment) {
    }

    public record ExportVO(Long id, Long requesterId, String requesterName, String reason,
                           String status, String fileName, Long approverId, String approvalComment,
                           LocalDateTime approveTime, LocalDateTime expireTime,
                           LocalDateTime createTime) {
    }

    public record AlertVO(Long id, String alertType, String level, String eventType,
                          String objectType, String objectId, String message, String status,
                          LocalDateTime createTime) {
    }

    public record ExportDownload(String fileName, byte[] content) {
    }
}
