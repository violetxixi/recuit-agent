package com.recruit.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 批量匹配与批量邀约 DTO。
 */
public final class BatchDtos {

    private BatchDtos() {
    }

    public record BatchMatchRequest(@NotEmpty List<Long> resumeIds, @NotNull Long jobId, boolean force) {
    }

    public record BatchMatchResult(Long taskId, String taskNo, int total, String status) {
    }

    public record BatchDraftRequest(@NotEmpty List<Long> matchIds, @NotBlank String interviewTime,
                                    String interviewMode, String location, String interviewer,
                                    Long templateId) {
    }

    public record BatchDraftResult(int success, int failed, List<Long> invitationIds, List<String> errors) {
    }

    public record BatchSendRequest(@NotEmpty List<Long> invitationIds, boolean confirm) {
    }

    public record BatchSendItem(Long invitationId, String status, String message) {
    }

    public record BatchSendResult(int total, int sent, int failed, List<BatchSendItem> items) {
    }
}
