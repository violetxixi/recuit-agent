package com.recruit.eval.controller;

import com.recruit.common.Result;
import com.recruit.conversation.dto.PageResult;
import com.recruit.eval.dto.EvalMetricsVO;
import com.recruit.eval.dto.GoldenEvalResult;
import com.recruit.eval.dto.ToolCallLogVO;
import com.recruit.eval.entity.AgentEvalCase;
import com.recruit.eval.service.GoldenEvalService;
import com.recruit.eval.service.ToolCallLogService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 评测治理接口。
 * <p>
 * 路径前缀（含 context-path）：/recruit/eval
 * <ul>
 *   <li>GET  /metrics               核心指标（工具选择准确率 / 长任务 P95 / 写操作误触发率）</li>
 *   <li>GET  /samples               评测样本分页（工具调用日志）</li>
 *   <li>POST /samples/{id}/annotate 人工标注期望工具，结果回流指标</li>
 * </ul>
 * 全部按 JWT 当前用户隔离。
 */
@RestController
@RequestMapping("/eval")
public class EvalController {

    private final ToolCallLogService logService;
    private final GoldenEvalService goldenEvalService;

    public EvalController(ToolCallLogService logService, GoldenEvalService goldenEvalService) {
        this.logService = logService;
        this.goldenEvalService = goldenEvalService;
    }

    /** 核心评测指标 */
    @GetMapping("/metrics")
    public Result<EvalMetricsVO> metrics() {
        return Result.success(logService.metrics());
    }

    /** 某个会话的工具执行轨迹（聊天页时间线） */
    @GetMapping("/trace")
    public Result<java.util.List<ToolCallLogVO>> trace(@RequestParam Long sessionId,
                                                       @RequestParam(defaultValue = "100") int limit) {
        return Result.success(logService.trace(sessionId, limit));
    }

    /** 黄金用例列表（P3）：展示输入、期望工具、所属域 */
    @GetMapping("/golden/cases")
    public Result<java.util.List<AgentEvalCase>> goldenCases() {
        return Result.success(goldenEvalService.listCases());
    }

    /** 一键离线运行黄金用例（P3）：不调用 LLM，只验证域路由 */
    @PostMapping("/golden/run")
    public Result<GoldenEvalResult> runGolden() {
        return Result.success(goldenEvalService.run());
    }

    /** 评测样本分页查询 */
    @GetMapping("/samples")
    public Result<PageResult<ToolCallLogVO>> samples(@RequestParam(required = false) String toolCode,
                                                     @RequestParam(required = false) Boolean annotated,
                                                     @RequestParam(required = false) Boolean success,
                                                     @RequestParam(defaultValue = "1") int page,
                                                     @RequestParam(defaultValue = "20") int size) {
        return Result.success(logService.list(toolCode, annotated, success, page, size));
    }

    /** 人工标注：写入期望工具，并立即回流到准确率统计 */
    @PostMapping("/samples/{id}/annotate")
    public Result<ToolCallLogVO> annotate(@PathVariable Long id,
                                          @RequestBody AnnotateRequest request) {
        return Result.success(logService.annotate(id, request == null ? null : request.getExpectedTool()));
    }

    /** 标注请求体 */
    public static class AnnotateRequest {

        /** 期望工具编码（与 @Tool(name) 一致） */
        private String expectedTool;

        public String getExpectedTool() {
            return expectedTool;
        }

        public void setExpectedTool(String expectedTool) {
            this.expectedTool = expectedTool;
        }
    }
}
