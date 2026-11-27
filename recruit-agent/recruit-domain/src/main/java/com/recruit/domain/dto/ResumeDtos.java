package com.recruit.domain.dto;

import jakarta.validation.constraints.NotEmpty;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 简历与候选人 DTO。
 */
public final class ResumeDtos {

    private ResumeDtos() {
    }

    public record ResumeVO(Long id, Long candidateId, String candidateName, String city,
                           String jobIntention, BigDecimal yearsOfExperience, String highestDegree,
                           String school, List<String> skills, String parseStatus,
                           BigDecimal confidence, String sourceType, LocalDateTime createTime,
                           Long mailId) {
    }

    public record ResumeDetailVO(Long id, Long candidateId, String name, String phoneMask, String emailMask,
                                 String city, String jobIntention, String highestDegree, String school,
                                 BigDecimal yearsOfExperience, String currentCompany, String currentTitle,
                                 List<String> skills, List<Map<String, Object>> education,
                                 List<Map<String, Object>> work, List<Map<String, Object>> project,
                                 Map<String, Object> confidence, List<Map<String, Object>> evidence,
                                 String parseStatus, String rawText, String modelName,
                                 String promptVersion, LocalDateTime parseTime) {
    }

    public record ResumeUpdateRequest(String name, String phone, String email, String city,
                                      String jobIntention, List<String> skills) {
    }

    /**
     * 简历人工修正（P0 FR-RESUME-03）：可编辑结构化字段，留痕并回退确认状态。
     */
    public record ResumeEditRequest(String name, String phone, String email, String city,
                                    String jobIntention, List<String> skills,
                                    List<Map<String, Object>> education,
                                    List<Map<String, Object>> work,
                                    List<Map<String, Object>> project) {
    }

    /**
     * 人工录入（解析失败兜底），生成 source_type=MANUAL 的简历版本。
     */
    public record ResumeManualRequest(Long candidateId, String name, String phone, String email,
                                      String city, String jobIntention, String rawText,
                                      List<String> skills) {
    }

    public record CandidateMergeRequest(Long targetCandidateId, String reason) {
    }

    public record CandidateSplitRequest(List<Long> resumeIds, String name) {
    }

    public record ParseResultVO(Long resumeId, Long candidateId, String parseStatus, String message) {
    }

    /**
     * 批量重新解析（P1 FR-RESUME-05）：模型升级或规则调整后回归。
     */
    public record BatchReparseRequest(@NotEmpty List<Long> resumeIds) {
    }

    public record BatchReparseItem(Long resumeId, Long newResumeId, String status, String message) {
    }

    public record BatchReparseResult(int total, int success, int failed, List<BatchReparseItem> items) {
    }
}
