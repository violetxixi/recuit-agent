package com.recruit.eval.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.recruit.agent.service.AgentIntentRouter;
import com.recruit.eval.dto.GoldenEvalResult;
import com.recruit.eval.entity.AgentEvalCase;
import com.recruit.eval.mapper.AgentEvalCaseMapper;
import com.recruit.tool.support.AgentToolCatalog;
import com.recruit.tool.support.AgentToolCatalog.Domain;
import com.recruit.tool.support.AgentToolCatalog.ToolMeta;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 黄金用例离线评测（P3）。
 * <p>
 * 对每条用例调用 {@link AgentIntentRouter}，判断期望工具所属域是否被路由命中：
 * <ul>
 *   <li>明确命中期望域：精确通过；</li>
 *   <li>路由为空 → 回退全量：工具仍可用，但记录为 fallback（路由不够精确）；</li>
 *   <li>命中了别的域：失败，期望工具不会被下发。</li>
 * </ul>
 * 该评测不调用模型，可在评测看板上一键运行，作为"改路由规则前后"的回归基线。
 */
@Service
public class GoldenEvalService {

    private final AgentEvalCaseMapper caseMapper;
    private final AgentIntentRouter intentRouter;

    public GoldenEvalService(AgentEvalCaseMapper caseMapper, AgentIntentRouter intentRouter) {
        this.caseMapper = caseMapper;
        this.intentRouter = intentRouter;
    }

    /** 查询全部黄金用例（含停用），用于看板展示 */
    public List<AgentEvalCase> listCases() {
        return caseMapper.selectList(new QueryWrapper<AgentEvalCase>().orderByAsc("id"));
    }

    /** 运行全部启用用例 */
    public GoldenEvalResult run() {
        List<AgentEvalCase> cases = caseMapper.selectList(
                new QueryWrapper<AgentEvalCase>().eq("enabled", 1).orderByAsc("id"));
        List<GoldenEvalResult.CaseResult> results = new ArrayList<>();
        List<GoldenEvalResult.CaseResult> failures = new ArrayList<>();
        Map<String, int[]> domainStats = new LinkedHashMap<>();
        int matched = 0;
        int precise = 0;
        int fallback = 0;

        for (AgentEvalCase evalCase : cases) {
            Set<Domain> routed = intentRouter.route(evalCase.getInputText());
            List<String> routedNames = routed.stream().map(Enum::name).sorted().toList();
            ToolMeta meta = AgentToolCatalog.of(evalCase.getExpectedTool());
            String expectedDomain = meta == null ? evalCase.getDomain() : meta.domain().name();
            boolean isFallback = routed.isEmpty();
            boolean isMatched = isFallback || routedNames.contains(expectedDomain);
            boolean isPrecise = !isFallback && routedNames.contains(expectedDomain);

            GoldenEvalResult.CaseResult result = new GoldenEvalResult.CaseResult(
                    evalCase.getCaseCode(),
                    expectedDomain,
                    evalCase.getInputText(),
                    evalCase.getExpectedTool(),
                    routedNames,
                    isFallback,
                    isMatched,
                    isPrecise);
            results.add(result);

            if (isMatched) {
                matched++;
            } else {
                failures.add(result);
            }
            if (isPrecise) {
                precise++;
            }
            if (isFallback) {
                fallback++;
            }
            int[] stat = domainStats.computeIfAbsent(expectedDomain, key -> new int[3]);
            stat[0]++;
            if (isMatched) {
                stat[1]++;
            }
            if (isFallback) {
                stat[2]++;
            }
        }

        List<GoldenEvalResult.DomainStat> stats = new ArrayList<>();
        domainStats.forEach((domain, stat) ->
                stats.add(new GoldenEvalResult.DomainStat(domain, stat[0], stat[1], stat[2])));

        int total = cases.size();
        return new GoldenEvalResult(
                total,
                matched,
                precise,
                ratio(matched, total),
                ratio(precise, total),
                fallback,
                total - matched,
                results,
                stats,
                failures);
    }

    private double ratio(int part, int total) {
        if (total <= 0) {
            return 0D;
        }
        return Math.round(part * 10000D / total) / 10000D;
    }
}
