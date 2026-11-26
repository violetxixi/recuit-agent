package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.common.api.PageResult;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.common.util.IdGen;
import com.recruit.common.util.JsonUtil;
import com.recruit.domain.entity.Task;
import com.recruit.domain.enums.TaskStatus;
import com.recruit.infra.mapper.TaskMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 任务中心：所有异步动作统一登记，支持进度、重试与幂等。
 */
@Service
@RequiredArgsConstructor
public class TaskService {

    private final TaskMapper taskMapper;

    public Task create(String taskType, String bizType, Long bizId, String idempotencyKey, Object payload) {
        Task existing = taskMapper.selectOne(new LambdaQueryWrapper<Task>()
                .eq(Task::getTaskType, taskType)
                .eq(Task::getIdempotencyKey, idempotencyKey));
        if (existing != null) {
            return existing;
        }
        Task task = new Task();
        task.setTaskNo(IdGen.taskNo());
        task.setTaskType(taskType);
        task.setBizType(bizType);
        task.setBizId(bizId);
        task.setStatus(TaskStatus.QUEUED.name());
        task.setProgress(0);
        task.setRetryCount(0);
        task.setMaxRetry(3);
        task.setIdempotencyKey(idempotencyKey);
        task.setPayloadJson(payload == null ? null : JsonUtil.safeJson(payload));
        task.setTraceId(IdGen.traceId());
        task.setCreateBy(com.recruit.common.security.SecurityUtils.userId());
        taskMapper.insert(task);
        return task;
    }

    public void markRunning(Long taskId) {
        Task task = taskMapper.selectById(taskId);
        if (task == null) {
            return;
        }
        task.setStatus(TaskStatus.RUNNING.name());
        task.setStartTime(LocalDateTime.now());
        task.setProgress(10);
        taskMapper.updateById(task);
    }

    public void updateProgress(Long taskId, int progress) {
        Task task = taskMapper.selectById(taskId);
        if (task == null) {
            return;
        }
        task.setProgress(Math.max(0, Math.min(100, progress)));
        taskMapper.updateById(task);
    }

    public void markSuccess(Long taskId) {
        Task task = taskMapper.selectById(taskId);
        if (task == null) {
            return;
        }
        task.setStatus(TaskStatus.SUCCESS.name());
        task.setProgress(100);
        task.setEndTime(LocalDateTime.now());
        taskMapper.updateById(task);
    }

    public void markFailed(Long taskId, String errorCode, String errorMsg) {
        Task task = taskMapper.selectById(taskId);
        if (task == null) {
            return;
        }
        task.setRetryCount(task.getRetryCount() + 1);
        task.setStatus(TaskStatus.FAILED.name());
        task.setErrorCode(errorCode);
        task.setErrorMsg(truncate(errorMsg));
        task.setEndTime(LocalDateTime.now());
        taskMapper.updateById(task);
    }

    public PageResult<Task> page(String status, String taskType, int pageNum, int pageSize) {
        LambdaQueryWrapper<Task> wrapper = new LambdaQueryWrapper<Task>()
                .eq(status != null && !status.isBlank(), Task::getStatus, status)
                .eq(taskType != null && !taskType.isBlank(), Task::getTaskType, taskType)
                .orderByDesc(Task::getId);
        Page<Task> page = taskMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return PageResult.of(page.getRecords(), page.getTotal(), pageNum, pageSize);
    }

    public List<Task> recent(int limit) {
        return taskMapper.selectList(new LambdaQueryWrapper<Task>()
                .orderByDesc(Task::getId).last("LIMIT " + limit));
    }

    public Task retry(Long id) {
        Task task = taskMapper.selectById(id);
        if (task == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "任务不存在");
        }
        if (task.getRetryCount() >= task.getMaxRetry()) {
            throw new BizException(ErrorCode.CONFLICT, "已达到最大重试次数");
        }
        task.setStatus(TaskStatus.QUEUED.name());
        task.setErrorMsg(null);
        task.setEndTime(null);
        taskMapper.updateById(task);
        return task;
    }

    private String truncate(String message) {
        if (message == null) {
            return null;
        }
        return message.length() > 500 ? message.substring(0, 500) : message;
    }
}
