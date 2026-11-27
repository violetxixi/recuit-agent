package com.recruit.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 邀约 DTO。
 */
public final class InvitationDtos {

    private InvitationDtos() {
    }

    public record DraftRequest(@NotNull Long matchId,
                               @NotNull String interviewTime,
                               String interviewMode,
                               String location,
                               String interviewer,
                               Long templateId) {
    }

    public record DraftUpdateRequest(String interviewTime, String interviewMode,
                                     String location, String interviewer, String subject, String body) {
    }

    public record PreviewVO(String subject, String body, String ics) {
    }

    public record ApprovalRequest(@NotBlank String action, String comment) {
    }

    public record InvitationVO(Long id, Long matchId, Long candidateId, String candidateName,
                               Long jobId, String jobTitle, String toEmail, String subject,
                               LocalDateTime interviewTime, String interviewMode, String location,
                               String interviewer, String status, String approvalComment,
                               LocalDateTime sentTime, Integer retryCount, String lastError,
                               LocalDateTime createTime, String icsContent,
                               String confirmToken, String responseStatus,
                               String calendarProvider, String calendarStatus,
                               LocalDateTime calendarSyncTime) {
    }

    public record SendResult(Long invitationId, String status, String message) {
    }

    public record TemplateVO(Long id, String templateCode, String templateName, String subjectTpl,
                             String bodyTpl, String variablesJson, boolean isDefault, String status) {
    }

    public record TemplateSaveRequest(@NotBlank String templateCode, @NotBlank String templateName,
                                      @NotBlank String subjectTpl, @NotBlank String bodyTpl,
                                      String variablesJson, Boolean isDefault, String status) {
    }

    public record BlacklistRequest(String email, Long candidateId, String source, String reason) {
    }

    public record BlacklistReleaseRequest(String reason) {
    }

    public record BlacklistVO(Long id, String emailMask, String phoneMask, String source,
                              String reason, String status, LocalDateTime createTime) {
    }

    public record InvitationQuery(String status, Long jobId, Integer pageNum, Integer pageSize,
                                  String startTime, String endTime) {
    }

    public record PagedInvitations(List<InvitationVO> rows, long total, int pageNum, int pageSize) {
    }
}
