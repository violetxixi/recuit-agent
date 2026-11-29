package com.recruit.eval.dto;

import java.util.List;

/**
 * 黄金用例离线运行结果（P3）。
 * <p>
 * 只评估"域路由是否把正确域的工具下发给模型"，不调用 LLM，因此可重复、零成本。
 * accuracy：命中或回退全量都算工具可用；preciseAccuracy：只有明确命中正确域才算精确。
 */
public record GoldenEvalResult(int total,
                               int matched,
                               int preciseMatched,
                               double accuracy,
                               double preciseAccuracy,
                               int fallbackCount,
                               int wrongCount,
                               List<CaseResult> cases,
                               List<DomainStat> domainStats,
                               List<CaseResult> failures) {

    /** 单条用例结果 */
    public record CaseResult(String caseCode,
                             String domain,
                             String inputText,
                             String expectedTool,
                             List<String> routedDomains,
                             boolean fallback,
                             boolean matched,
                             boolean precise) {
    }

    /** 按域汇总 */
    public record DomainStat(String domain, int total, int matched, int fallback) {
    }
}
