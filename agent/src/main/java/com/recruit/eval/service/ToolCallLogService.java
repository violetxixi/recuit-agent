package com.recruit.eval.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.PageResult;
import com.recruit.eval.dto.EvalMetricsVO;
import com.recruit.eval.dto.ToolCallLogVO;
import com.recruit.eval.entity.ToolCallLog;
import com.recruit.eval.mapper.ToolCallLogMapper;
import com.recruit.task.entity.AsyncTask;
import com.recruit.task.mapper.AsyncTaskMapper;
import com.recruit.tool.support.AgentQueryContext;
import com.recruit.tool.support.AgentToolCatalog;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 评测治理服务：工具调用日志采集 + 指标统计 + 人工标注回流。
 * <p>
 * 采集原则：
 * <ul>
 *   <li>日志写入完全异步（独立单线程 + 有界队列），队列满直接丢弃，<b>绝不阻塞工具调用与对话</b>；</li>
 *   <li>写库失败只记日志，不影响业务返回；</li>
 *   <li>所有查询/标注严格按当前登录用户隔离。</li>
 * </ul>
 * 指标口径见 {@link EvalMetricsVO}。
 */
@Service
public class ToolCallLogService {

    private static final Logger log = LoggerFactory.getLogger(ToolCallLogService.class);

    /** 写工具集合：以 AgentToolCatalog 为唯一真源，避免与工具目录漂移 */
    private static final Set<String> WRITE_TOOLS = AgentToolCatalog.writeTools();

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;

    private final ToolCallLogMapper logMapper;
    private final AsyncTaskMapper asyncTaskMapper;

    /** 日志落库线程池：单线程串行写，队列满直接丢弃（评测数据可容忍少量丢失） */
    private final ExecutorService writer;

    public ToolCallLogService(ToolCallLogMapper logMapper, AsyncTaskMapper asyncTaskMapper) {
        this.logMapper = logMapper;
        this.asyncTaskMapper = asyncTaskMapper;
        this.writer = new ThreadPoolExecutor(
                1, 1, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(1000),
                runnable -> {
                    Thread thread = new Thread(runnable, "tool-call-log");
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.DiscardPolicy());
    }

    @PreDestroy
    public void shutdown() {
        writer.shutdownNow();
    }

    /**
     * 异步记录一次工具调用。
     * <p>
     * 线程池满（DiscardPolicy）或写库失败都不会影响调用方。
     */
    public void recordAsync(String toolCode, String queryText, boolean success, long elapsedMs) {
        if (toolCode == null || toolCode.isBlank()) {
            return;
        }
        Long userId = currentUserIdQuietly();
        ToolCallLog entity = new ToolCallLog();
        entity.setUserId(userId);
        entity.setSessionId(AgentQueryContext.getSessionId());
        entity.setToolCode(toolCode);
        entity.setQueryText(truncate(queryText));
        entity.setWriteOperation(WRITE_TOOLS.contains(toolCode) ? 1 : 0);
        entity.setSuccess(success ? 1 : 0);
        entity.setElapsedMs(elapsedMs);
        entity.setAnnotated(0);
        entity.setCreateTime(LocalDateTime.now());
        try {
            writer.execute(() -> insertQuietly(entity));
        } catch (RejectedExecutionException e) {
            // DiscardPolicy 下不会走到这里，保留兜底分支
            log.debug("工具调用日志队列已满，丢弃一条记录 tool={}", toolCode);
        }
    }

    /** 是否为写操作工具（供委派工具等外部记录使用） */
    public boolean isWriteTool(String toolCode) {
        return toolCode != null && WRITE_TOOLS.contains(toolCode);
    }

    /**
     * 查询某个会话的工具执行轨迹（P2）。
     * <p>
     * 按时间正序返回，前端在聊天页以时间线展示"调了什么工具、成功与否、耗时"。
     * 严格按当前用户 + 会话隔离，越权会话自然查不到数据。
     */
    public List<ToolCallLogVO> trace(Long sessionId, int limit) {
        Long userId = currentUserId();
        if (sessionId == null) {
            return List.of();
        }
        int size = Math.min(Math.max(limit, 1), 200);
        QueryWrapper<ToolCallLog> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId)
                .eq("session_id", sessionId)
                .orderByAsc("create_time")
                .orderByAsc("id")
                .last("LIMIT " + size);
        try {
            List<ToolCallLog> list = logMapper.selectList(wrapper);
            List<ToolCallLogVO> result = new ArrayList<>();
            for (ToolCallLog item : list) {
                result.add(ToolCallLogVO.from(item));
            }
            return result;
        } catch (DataAccessException e) {
            log.error("查询执行轨迹失败 userId={}, sessionId={}", userId, sessionId, e);
            throw new BusinessException("执行轨迹查询失败，请稍后重试");
        }
    }

    // ==================== 样本查询 / 标注 ====================

    /** 分页查询当前用户的评测样本（工具调用日志） */
    public PageResult<ToolCallLogVO> list(String toolCode, Boolean annotated, Boolean success, int page, int size) {
        Long userId = currentUserId();
        int pageNo = Math.max(page, 1);
        int pageSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);

        QueryWrapper<ToolCallLog> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId);
        if (toolCode != null && !toolCode.isBlank()) {
            wrapper.eq("tool_code", toolCode.trim());
        }
        if (annotated != null) {
            wrapper.eq("annotated", annotated ? 1 : 0);
        }
        if (success != null) {
            wrapper.eq("success", success ? 1 : 0);
        }
        wrapper.orderByDesc("create_time").orderByDesc("id");

        try {
            Page<ToolCallLog> result = logMapper.selectPage(new Page<>(pageNo, pageSize), wrapper);
            List<ToolCallLogVO> records = new ArrayList<>();
            for (ToolCallLog item : result.getRecords()) {
                records.add(ToolCallLogVO.from(item));
            }
            return new PageResult<>(pageNo, pageSize, result.getTotal(), records);
        } catch (DataAccessException e) {
            log.error("查询评测样本失败 userId={}", userId, e);
            throw new BusinessException("评测样本查询失败，请稍后重试");
        }
    }

    /**
     * 人工标注一条样本的"期望工具"。
     * <p>
     * 标注结果回流：expected_tool 写入后，is_correct = expected_tool 是否等于实际 tool_code，
     * 直接参与工具选择准确率统计。
     */
    public ToolCallLogVO annotate(Long id, String expectedTool) {
        Long userId = currentUserId();
        if (id == null || id < 1) {
            throw new BusinessException("样本 id 必须为正整数");
        }
        if (expectedTool == null || expectedTool.isBlank()) {
            throw new BusinessException("请填写期望工具（应为实际的工具编码）");
        }
        ToolCallLog entity = logMapper.selectById(id);
        if (entity == null) {
            throw new BusinessException("样本不存在");
        }
        if (!userId.equals(entity.getUserId())) {
            throw new BusinessException(403, "无权标注他人的工具调用样本");
        }
        String expected = expectedTool.trim();
        entity.setExpectedTool(expected);
        entity.setAnnotated(1);
        entity.setIsCorrect(expected.equals(entity.getToolCode()) ? 1 : 0);
        entity.setAnnotateTime(LocalDateTime.now());
        try {
            logMapper.updateById(entity);
        } catch (DataAccessException e) {
            log.error("标注样本失败 id={}, userId={}", id, userId, e);
            throw new BusinessException("标注失败，请稍后重试");
        }
        return ToolCallLogVO.from(entity);
    }

    // ==================== 指标统计 ====================

    /** 计算当前用户的评测指标（三个核心指标 + 基础计数） */
    public EvalMetricsVO metrics() {
        Long userId = currentUserId();
        EvalMetricsVO vo = new EvalMetricsVO();

        long total = count(userId, null);
        long annotated = count(userId, w -> w.eq("annotated", 1));
        long correct = count(userId, w -> w.eq("annotated", 1).eq("is_correct", 1));
        vo.setToolCallTotal(total);
        vo.setAnnotatedSamples(annotated);
        vo.setCorrectSamples(correct);
        vo.setToolSelectionAccuracy(ratio(correct, annotated));

        long writeTotal = count(userId, w -> w.eq("write_operation", 1));
        // 误触发 = 执行失败 或 人工标注为"选错工具"
        long misfire = count(userId, w -> w.eq("write_operation", 1)
                .and(x -> x.eq("success", 0)
                        .or(y -> y.eq("annotated", 1).eq("is_correct", 0))));
        vo.setWriteCallTotal(writeTotal);
        vo.setWriteMisfireCount(misfire);
        vo.setWriteMisfireRate(ratio(misfire, writeTotal));

        fillLongTaskP95(userId, vo);
        return vo;
    }

    /** 长任务 P95：只统计已结束（finish_time 非空）的异步任务 */
    private void fillLongTaskP95(Long userId, EvalMetricsVO vo) {
        try {
            QueryWrapper<AsyncTask> wrapper = new QueryWrapper<>();
            wrapper.eq("user_id", userId)
                    .isNotNull("finish_time")
                    .select("create_time", "finish_time");
            List<AsyncTask> tasks = asyncTaskMapper.selectList(wrapper);
            List<Long> durations = new ArrayList<>();
            for (AsyncTask task : tasks) {
                if (task == null || task.getCreateTime() == null || task.getFinishTime() == null) {
                    continue;
                }
                long ms = Duration.between(task.getCreateTime(), task.getFinishTime()).toMillis();
                durations.add(Math.max(ms, 0));
            }
            vo.setLongTaskSampleCount((long) durations.size());
            vo.setLongTaskP95Ms(p95(durations));
        } catch (RuntimeException e) {
            // 指标统计失败不应影响看板其他数据：降级为 0 并记录
            log.warn("长任务 P95 统计失败 userId={}: {}", userId, e.getMessage());
            vo.setLongTaskSampleCount(0L);
            vo.setLongTaskP95Ms(0L);
        }
    }

    /** 升序排序后取 P95 位置（最近秩法）；空集合返回 0 */
    private long p95(List<Long> durations) {
        if (durations.isEmpty()) {
            return 0L;
        }
        durations.sort(Long::compareTo);
        int index = (int) Math.ceil(durations.size() * 0.95) - 1;
        return durations.get(Math.max(0, Math.min(index, durations.size() - 1)));
    }

    /** 计数：extra 为空表示只按用户过滤 */
    private long count(Long userId, java.util.function.Consumer<QueryWrapper<ToolCallLog>> extra) {
        QueryWrapper<ToolCallLog> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId);
        if (extra != null) {
            extra.accept(wrapper);
        }
        try {
            Long value = logMapper.selectCount(wrapper);
            return value == null ? 0L : value;
        } catch (DataAccessException e) {
            log.warn("统计工具调用日志失败 userId={}: {}", userId, e.getMessage());
            return 0L;
        }
    }

    /** 比率：分母为 0 返回 0，结果保留 4 位小数 */
    private double ratio(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0D;
        }
        return Math.round(numerator * 10000.0 / denominator) / 10000.0;
    }

    // ==================== 内部辅助 ====================

    private void insertQuietly(ToolCallLog entity) {
        try {
            logMapper.insert(entity);
        } catch (RuntimeException e) {
            log.warn("工具调用日志落库失败 tool={}: {}", entity.getToolCode(), e.getMessage());
        }
    }

    private Long currentUserId() {
        Long userId = CurrentUserHolder.getUserId();
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        return userId;
    }

    private Long currentUserIdQuietly() {
        try {
            return CurrentUserHolder.getUserId();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String truncate(String text) {
        if (text == null) {
            return null;
        }
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() <= 500 ? flat : flat.substring(0, 500);
    }
}
