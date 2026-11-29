package com.recruit.resume.controller;

import com.recruit.common.Result;
import com.recruit.conversation.dto.PageResult;
import com.recruit.resume.dto.MatchResultVO;
import com.recruit.resume.dto.MatchRunRequest;
import com.recruit.resume.dto.MatchWeightRequest;
import com.recruit.resume.service.MatchService;
import com.recruit.task.dto.AsyncTaskType;
import com.recruit.task.dto.AsyncTaskVO;
import com.recruit.task.service.AsyncTaskService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 简历-岗位匹配接口。
 * 路径前缀（含 context-path）：/recruit/matches
 * <p>
 * 评分维度与权重均可配置；resumeIds 为空时对当前用户全部已解析简历批量匹配。
 */
@RestController
@RequestMapping("/matches")
public class MatchController {

    private final MatchService service;
    private final AsyncTaskService taskService;

    public MatchController(MatchService service, AsyncTaskService taskService) {
        this.service = service;
        this.taskService = taskService;
    }

    /** 查询当前用户权重配置（未配置返回默认 15/20/35/15/15） */
    @GetMapping("/weights")
    public Result<MatchWeightRequest> getWeights() {
        return Result.success(service.getWeights());
    }

    /** 更新当前用户权重配置 */
    @PutMapping("/weights")
    public Result<MatchWeightRequest> updateWeights(@RequestBody MatchWeightRequest request) {
        return Result.success(service.updateWeights(request));
    }

    /** 执行匹配：单条或批量（resumeIds 为空 = 全部已解析简历） */
    @PostMapping("/run")
    public Result<List<MatchResultVO>> run(@RequestBody MatchRunRequest request) {
        return Result.success(service.run(request));
    }

    /**
     * 执行匹配（异步）：立即返回 taskId，用 GET /tasks/{id} 查询进度与结果。
     * 批量匹配可能耗时较长，推荐使用本接口避免请求超时。
     */
    @PostMapping("/run-task")
    public Result<AsyncTaskVO> runTask(@RequestBody MatchRunRequest request) {
        return Result.success(taskService.submit(AsyncTaskType.MATCH_RUN, request.getJdId(), "简历-岗位匹配",
                () -> service.run(request)));
    }

    /** 分页查询匹配结果（可按 JD 过滤，按总分倒序） */
    @GetMapping
    public Result<PageResult<MatchResultVO>> list(
            @RequestParam(required = false) Long jdId,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(required = false, defaultValue = "10") int size) {
        return Result.success(service.list(jdId, page, size));
    }

    /** 匹配结果详情 */
    @GetMapping("/{id}")
    public Result<MatchResultVO> detail(@PathVariable Long id) {
        return Result.success(service.detail(id));
    }

    /** 删除单条匹配结果 */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.success();
    }
}
