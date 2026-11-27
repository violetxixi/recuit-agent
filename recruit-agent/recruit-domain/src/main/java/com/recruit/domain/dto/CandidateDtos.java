package com.recruit.domain.dto;

/**
 * 候选人 DTO。
 */
public final class CandidateDtos {

    private CandidateDtos() {
    }

    /**
     * 合并/拆分结果摘要。
     */
    public record SummaryVO(Long candidateId, String name, int resumeCount) {
    }
}
