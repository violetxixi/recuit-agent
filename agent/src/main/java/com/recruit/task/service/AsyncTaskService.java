package com.recruit.task.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.PageResult;
import com.recruit.task.dto.AsyncTaskStatus;
import com.recruit.task.dto.AsyncTaskType;
import com.recruit.task.dto.AsyncTaskVO;
import com.recruit.task.entity.AsyncTask;
import com.recruit.task.mapper.AsyncTaskMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 异步任务服务：长耗时任务统一"提交 → 查状态"。
 * <p>
 * 统一约定：
 * <ul>
 *   <li>状态：PENDING / RUNNING / SUCCESS / FAILED / CANCELLED（见 {@link AsyncTaskStatus}）；</li>
 *   <li>提交接口立即返回 taskId，不再阻塞 HTTP/聊天请求；</li>
 *   <li>同一用户 + 同一任务类型 + 同一业务 id 已有进行中任务时，直接返回既有任务（幂等，避免重复触发）；</li>
 *   <li>查询/取消严格按 user_id 隔离，越权返回 403；</li>
 *   <li>只有 PENDING 状态可取消；RUNNING 后 JDBC/IMAP 无法可靠中断，禁止假取消。</li>
 * </ul>
 * 线程池独立于工具执行池，避免长任务挤占工具调用。
 */
@Service
public class AsyncTaskService {

    private static final Logger log = LoggerFactory.getLogger(AsyncTaskService.class);

    private static final int POOL_SIZE = 2;
    private static final int QUEUE_CAPACITY = 100;
    /** 各类型任务的执行超时（分钟）：到点后尽量中断并标记 FAILED，避免任务永久挂着 */
    private static final int MAIL_SYNC_TIMEOUT_MINUTES = 10;
    private static final int RESUME_REPARSE_TIMEOUT_MINUTES = 5;
    private static final int MATCH_RUN_TIMEOUT_MINUTES = 15;

    private final AsyncTaskMapper taskMapper;
    private final ObjectMapper objectMapper;
    private final ExecutorService pool;
    private final ScheduledExecutorService timeoutWatchdog;
    /** taskId → Future，用于取消 PENDING 任务与超时中断 */
    private final Map<Long, Future<?>> running = new ConcurrentHashMap<>();
    /** 已被看门狗判定超时的任务，执行线程收尾时不能覆盖超时终态 */
    private final Set<Long> timedOut = ConcurrentHashMap.newKeySet();

    public AsyncTaskService(AsyncTaskMapper taskMapper, ObjectMapper objectMapper) {
        this.taskMapper = taskMapper;
        this.objectMapper = objectMapper;
        this.pool = new ThreadPoolExecutor(
                POOL_SIZE, POOL_SIZE, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(QUEUE_CAPACITY),
                runnable -> {
                    Thread thread = new Thread(runnable, "async-task");
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
        this.timeoutWatchdog = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "async-task-timeout");
            thread.setDaemon(true);
            return thread;
        });
    }

    @PreDestroy
    public void shutdown() {
        timeoutWatchdog.shutdownNow();
        pool.shutdownNow();
    }

    /**
     * 提交异步任务。
     *
     * @param type  任务类型
     * @param bizId 业务 id（邮件同步=mailboxId，重解析=resumeId，匹配=jdId）
     * @param title 任务标题（展示用）
     * @param work  实际执行逻辑，返回值会序列化到 result
     * @return 任务视图（新建或已存在的进行中任务）
     */
    public AsyncTaskVO submit(AsyncTaskType type, Long bizId, String title, Supplier<Object> work) {
        Long userId = requireUserId();
        AsyncTask existing = findRunning(userId, type, bizId);
        if (existing != null) {
            return toVO(existing);
        }

        LocalDateTime now = LocalDateTime.now();
        AsyncTask task = new AsyncTask();
        task.setUserId(userId);
        task.setTaskType(type.name());
        task.setBizId(bizId);
        task.setTitle(title);
        task.setStatus(AsyncTaskStatus.PENDING.name());
        task.setProgress(0);
        task.setMessage("任务已提交，等待执行");
        task.setCreateTime(now);
        task.setUpdateTime(now);
        taskMapper.insert(task);

        SecurityContext context = SecurityContextHolder.getContext();
        try {
            Future<?> future = pool.submit(() -> runTask(task.getId(), context, work));
            running.put(task.getId(), future);
            scheduleTimeout(task.getId(), future, timeoutMinutes(type));
        } catch (RejectedExecutionException e) {
            log.warn("异步任务队列已满 type={}, userId={}", type, userId);
            finish(task.getId(), AsyncTaskStatus.FAILED, "任务队列繁忙，请稍后重试", null);
            throw new BusinessException("任务队列繁忙，请稍后重试");
        }
        return toVO(task);
    }

    /** 查询任务（仅本人） */
    public AsyncTaskVO get(Long taskId) {
        AsyncTask task = requireOwned(taskId);
        return toVO(task);
    }

    /** 分页查询本人的任务 */
    public PageResult<AsyncTaskVO> list(String taskType, int page, int size) {
        Long userId = requireUserId();
        int pageNo = Math.max(page, 1);
        int pageSize = Math.min(Math.max(size, 1), 50);
        QueryWrapper<AsyncTask> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId);
        if (taskType != null && !taskType.isBlank()) {
            wrapper.eq("task_type", taskType.trim().toUpperCase());
        }
        wrapper.orderByDesc("create_time").orderByDesc("id");
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<AsyncTask> result =
                taskMapper.selectPage(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(pageNo, pageSize), wrapper);
        List<AsyncTaskVO> records = result.getRecords().stream().map(this::toVO).toList();
        return new PageResult<>(pageNo, pageSize, result.getTotal(), records);
    }

    /** 取消任务：仅 PENDING 可取消 */
    public AsyncTaskVO cancel(Long taskId) {
        AsyncTask task = requireOwned(taskId);
        if (!AsyncTaskStatus.PENDING.name().equals(task.getStatus())) {
            throw new BusinessException("任务已开始或已结束，无法取消");
        }
        Future<?> future = running.get(taskId);
        if (future != null) {
            future.cancel(false);
        }
        finish(taskId, AsyncTaskStatus.CANCELLED, "任务已取消", null);
        running.remove(taskId);
        return get(taskId);
    }

    // ==================== 内部实现 ====================

    private void runTask(Long taskId, SecurityContext context, Supplier<Object> work) {
        SecurityContextHolder.setContext(context);
        try {
            update(taskId, task -> {
                task.setStatus(AsyncTaskStatus.RUNNING.name());
                task.setProgress(10);
                task.setMessage("任务执行中");
            });
            Object result = work.get();
            String resultJson = null;
            if (result != null) {
                try {
                    resultJson = objectMapper.writeValueAsString(result);
                } catch (Exception e) {
                    resultJson = "{\"warning\":\"结果序列化失败\"}";
                }
            }
            finish(taskId, AsyncTaskStatus.SUCCESS, "任务完成", resultJson);
        } catch (BusinessException e) {
            log.warn("异步任务业务失败 taskId={}, message={}", taskId, e.getMessage());
            finish(taskId, AsyncTaskStatus.FAILED, null, null, e.getMessage());
        } catch (Exception e) {
            log.error("异步任务执行异常 taskId={}", taskId, e);
            finish(taskId, AsyncTaskStatus.FAILED, null, null, "任务执行失败：" + friendly(e));
        } finally {
            running.remove(taskId);
            timedOut.remove(taskId);
            SecurityContextHolder.clearContext();
        }
    }

    private void scheduleTimeout(Long taskId, Future<?> future, int minutes) {
        timeoutWatchdog.schedule(() -> {
            if (future.isDone()) {
                return;
            }
            // 先标记超时，再取消；执行线程若稍后返回成功/失败，finish() 会因标记而跳过，保留超时终态
            timedOut.add(taskId);
            future.cancel(true);
            running.remove(taskId);
            log.warn("异步任务执行超时 taskId={}, timeout={}min", taskId, minutes);
            writeFinal(taskId, AsyncTaskStatus.FAILED, null, null,
                    "任务执行超时（" + minutes + " 分钟），已尝试中断；如需继续请重新提交");
        }, minutes, TimeUnit.MINUTES);
    }

    private int timeoutMinutes(AsyncTaskType type) {
        return switch (type) {
            case MAIL_SYNC -> MAIL_SYNC_TIMEOUT_MINUTES;
            case RESUME_REPARSE -> RESUME_REPARSE_TIMEOUT_MINUTES;
            case MATCH_RUN -> MATCH_RUN_TIMEOUT_MINUTES;
        };
    }

    private void finish(Long taskId, AsyncTaskStatus status, String message, String resultJson) {
        finish(taskId, status, message, resultJson, null);
    }

    private void finish(Long taskId, AsyncTaskStatus status, String message, String resultJson, String error) {
        if (timedOut.contains(taskId)) {
            log.info("任务已判定超时，忽略执行线程的收尾状态 taskId={}, status={}", taskId, status);
            return;
        }
        writeFinal(taskId, status, message, resultJson, error);
    }

    /** 写入终态（不做超时判断，供看门狗使用） */
    private void writeFinal(Long taskId, AsyncTaskStatus status, String message, String resultJson, String error) {
        try {
            update(taskId, task -> {
                task.setStatus(status.name());
                task.setProgress(AsyncTaskStatus.SUCCESS.equals(status) ? 100 : task.getProgress());
                task.setMessage(message);
                task.setResultJson(resultJson);
                task.setErrorMessage(error);
                task.setFinishTime(LocalDateTime.now());
            });
        } catch (RuntimeException e) {
            log.error("更新任务终态失败 taskId={}, status={}", taskId, status, e);
        }
    }

    private void update(Long taskId, Consumer<AsyncTask> mutator) {
        try {
            AsyncTask task = taskMapper.selectById(taskId);
            if (task == null) {
                return;
            }
            mutator.accept(task);
            task.setUpdateTime(LocalDateTime.now());
            taskMapper.updateById(task);
        } catch (RuntimeException e) {
            log.error("更新异步任务失败 taskId={}", taskId, e);
        }
    }

    private AsyncTask findRunning(Long userId, AsyncTaskType type, Long bizId) {
        try {
            QueryWrapper<AsyncTask> wrapper = new QueryWrapper<>();
            wrapper.eq("user_id", userId)
                    .eq("task_type", type.name())
                    .in("status", AsyncTaskStatus.PENDING.name(), AsyncTaskStatus.RUNNING.name())
                    .orderByDesc("id")
                    .last("limit 1");
            if (bizId != null) {
                wrapper.eq("biz_id", bizId);
            }
            return taskMapper.selectOne(wrapper);
        } catch (RuntimeException e) {
            log.warn("查询进行中任务失败，按无重复任务处理: {}", e.getMessage());
            return null;
        }
    }

    private AsyncTask requireOwned(Long taskId) {
        if (taskId == null || taskId < 1) {
            throw new BusinessException("任务 id 必须为正整数");
        }
        AsyncTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw new BusinessException("任务不存在：" + taskId);
        }
        Long userId = requireUserId();
        if (!userId.equals(task.getUserId())) {
            throw new BusinessException(403, "无权访问其他用户的任务");
        }
        return task;
    }

    private Long requireUserId() {
        Long userId = CurrentUserHolder.getUserId();
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        return userId;
    }

    private AsyncTaskVO toVO(AsyncTask task) {
        AsyncTaskVO vo = new AsyncTaskVO();
        vo.setId(task.getId());
        vo.setTaskType(task.getTaskType());
        vo.setBizId(task.getBizId());
        vo.setTitle(task.getTitle());
        vo.setStatus(task.getStatus());
        vo.setProgress(task.getProgress());
        vo.setMessage(task.getMessage());
        vo.setErrorMessage(task.getErrorMessage());
        vo.setCreateTime(task.getCreateTime());
        vo.setFinishTime(task.getFinishTime());
        if (task.getResultJson() != null && !task.getResultJson().isBlank()) {
            try {
                JsonNode node = objectMapper.readTree(task.getResultJson());
                vo.setResult(node);
            } catch (Exception e) {
                log.warn("任务结果 JSON 解析失败 taskId={}", task.getId());
            }
        }
        return vo;
    }

    private String friendly(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }
}
