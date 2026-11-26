package com.recruit.web.controller;

import com.recruit.app.service.TaskService;
import com.recruit.common.api.PageResult;
import com.recruit.common.api.R;
import com.recruit.domain.entity.Task;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 任务中心。
 */
@RestController
@RequestMapping("/recruit/tasks")
@RequiredArgsConstructor
public class TaskController {

    private final TaskService taskService;

    @GetMapping
    @PreAuthorize("hasAuthority('recruit:task:list')")
    public R<PageResult<Task>> page(@RequestParam(required = false) String status,
                                    @RequestParam(required = false) String taskType,
                                    @RequestParam(defaultValue = "1") Integer pageNum,
                                    @RequestParam(defaultValue = "10") Integer pageSize) {
        return R.ok(taskService.page(status, taskType, pageNum, pageSize));
    }

    @PostMapping("/{id}/retry")
    @PreAuthorize("hasAuthority('recruit:task:retry')")
    public R<Task> retry(@PathVariable Long id) {
        return R.ok(taskService.retry(id));
    }
}
