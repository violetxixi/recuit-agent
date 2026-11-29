package com.recruit.task.controller;

import com.recruit.common.Result;
import com.recruit.conversation.dto.PageResult;
import com.recruit.task.dto.AsyncTaskVO;
import com.recruit.task.service.AsyncTaskService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 异步任务查询接口（统一"提交-查询状态"模式的查询侧）。
 * <p>
 * 路径前缀（含 context-path）：/recruit/tasks
 * 提交侧入口在各业务模块：邮件同步 / 简历重解析 / 批量匹配。
 * 全部按 JWT 用户隔离。
 */
@RestController
@RequestMapping("/tasks")
public class AsyncTaskController {

    private final AsyncTaskService taskService;

    public AsyncTaskController(AsyncTaskService taskService) {
        this.taskService = taskService;
    }

    /** 查询单个任务状态 */
    @GetMapping("/{id}")
    public Result<AsyncTaskVO> get(@PathVariable Long id) {
        return Result.success(taskService.get(id));
    }

    /** 查询本人的任务列表（可按类型过滤） */
    @GetMapping
    public Result<PageResult<AsyncTaskVO>> list(@RequestParam(required = false) String taskType,
                                                @RequestParam(defaultValue = "1") int page,
                                                @RequestParam(defaultValue = "20") int size) {
        return Result.success(taskService.list(taskType, page, size));
    }

    /** 取消任务（仅 PENDING 可取消） */
    @PostMapping("/{id}/cancel")
    public Result<AsyncTaskVO> cancel(@PathVariable Long id) {
        return Result.success(taskService.cancel(id));
    }
}
