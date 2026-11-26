package com.recruit.domain.dto;

import jakarta.validation.constraints.NotBlank;

import java.time.LocalDateTime;

/**
 * 统一审批中心 DTO。
 */
public final class ApprovalDtos {

    private ApprovalDtos() {
    }

    public record ApprovalVO(Long id, String approvalNo, String bizType, Long bizId, String title,
                             String riskLevel, String approvalMode, Integer requiredCount,
                             Integer approvedCount, String status, Long applicantId,
                             String approverIds, String lastComment, LocalDateTime expireTime,
                             LocalDateTime finishTime, LocalDateTime createTime) {
    }

    public record HandleRequest(@NotBlank String action, String comment) {
    }

    public record ApprovalQuery(String bizType, String status, Boolean mine,
                                Integer pageNum, Integer pageSize) {
    }

    public record PendingCount(long pending, long mine) {
    }
}
