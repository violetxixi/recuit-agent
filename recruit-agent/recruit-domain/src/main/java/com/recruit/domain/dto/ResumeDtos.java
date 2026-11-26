package com.recruit.domain.dto;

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

    public record ParseResultVO(Long resumeId, Long candidateId, String parseStatus, String message) {
    }
}
