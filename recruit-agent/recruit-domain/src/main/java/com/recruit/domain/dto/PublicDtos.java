package com.recruit.domain.dto;

import jakarta.validation.constraints.NotBlank;

import java.time.LocalDateTime;

/**
 * 候选人只读确认页 DTO（无需登录）。
 */
public final class PublicDtos {

    private PublicDtos() {
    }

    public record PublicInvitationVO(String candidateName, String jobTitle, String companyName,
                                     LocalDateTime interviewTime, String interviewMode, String location,
                                     String interviewer, String status, String responseStatus,
                                     String responseNote, LocalDateTime responseTime) {
    }

    public record RespondRequest(@NotBlank String action, String note, String preferredTime) {
    }

    public record RespondResult(String status, String responseStatus, String message) {
    }
}
