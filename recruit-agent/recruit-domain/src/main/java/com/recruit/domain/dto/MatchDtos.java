package com.recruit.domain.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 岗位、匹配 DTO。
 */
public final class MatchDtos {

    private MatchDtos() {
    }

    public record JobSaveRequest(String jobCode, String title, Long deptId, String city,
                                 String jobType, String jdText, String requirementsJson) {
    }

    public record JobVO(Long id, String jobCode, String title, String city, String jobType,
                        String status, Integer version, Long ownerUserId, Integer recommendScore,
                        Integer holdScore, String degreeRequired, BigDecimal minYears,
                        String cityRequired, List<String> skillsRequired, long matchCount) {
    }

    public record MatchRunRequest(@NotEmpty List<Long> resumeIds, @NotNull Long jobId, boolean force) {
    }

    public record MatchVO(Long id, Long resumeId, Long candidateId, String candidateName,
                          Long jobId, String jobTitle, BigDecimal matchScore, String aiConclusion,
                          String decision, String decisionReason, boolean degraded,
                          LocalDateTime createTime) {
    }

    public record DimensionVO(String code, String name, int score, double weight, int evidenceCount) {
    }

    public record EvidenceVO(String field, String text, String source, Integer offset) {
    }

    public record MatchDetailVO(Long id, String candidateName, String jobTitle, BigDecimal matchScore,
                                String aiConclusion, List<DimensionVO> dimensions, List<String> strengths,
                                List<String> gaps, List<EvidenceVO> evidence, String decision,
                                String decisionReason, boolean overrideFlag, String model,
                                String promptVersion, boolean degraded, Integer elapsedMs,
                                String resumeSummary, LocalDateTime createTime) {
    }

    public record DecisionRequest(@NotNull String decision, String reason) {
    }

    public record MatchTaskVO(List<Long> taskIds, List<Long> matchIds, String status) {
    }
}
