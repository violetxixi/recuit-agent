package com.recruit.personaltool.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.PageResult;
import com.recruit.personaltool.entity.PersonalTool;
import com.recruit.personaltool.entity.PersonalToolCallLog;
import com.recruit.personaltool.mapper.PersonalToolCallLogMapper;
import com.recruit.personaltool.mapper.PersonalToolMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 个人工具调用日志服务。
 * <p>
 * 写入完全异步（单线程 + 有界队列，队列满直接丢弃），绝不阻塞工具调用；
 * 同时在同一个异步任务里回写工具的累计调用次数与最近调用状态，
 * 避免为统计再增加一次同步写库。
 * 查询严格按当前登录用户隔离。
 */
@Service
public class PersonalToolCallLogService {

    private static final Logger log = LoggerFactory.getLogger(PersonalToolCallLogService.class);

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_TEXT_CHARS = 1000;

    private final PersonalToolCallLogMapper logMapper;
    private final PersonalToolMapper toolMapper;
    private final ExecutorService writer;

    public PersonalToolCallLogService(PersonalToolCallLogMapper logMapper, PersonalToolMapper toolMapper) {
        this.logMapper = logMapper;
        this.toolMapper = toolMapper;
        this.writer = new ThreadPoolExecutor(
                1, 1, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(1000),
                runnable -> {
                    Thread thread = new Thread(runnable, "personal-tool-log");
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
     * 异步记录一次个人工具调用，并更新工具统计。
     * <p>
     * 线程池满（DiscardPolicy）或写库失败都不会影响调用方。
     */
    public void recordAsync(PersonalTool tool, Long sessionId, String requestSummary,
                            String responseSummary, String errorMessage,
                            boolean success, long elapsedMs) {
        if (tool == null || tool.getId() == null) {
            return;
        }
        PersonalToolCallLog entity = new PersonalToolCallLog();
        entity.setUserId(tool.getUserId());
        entity.setToolId(tool.getId());
        entity.setToolCode(tool.getToolCode());
        entity.setToolType(tool.getToolType());
        entity.setSuccess(success ? 1 : 0);
        entity.setElapsedMs(elapsedMs);
        entity.setRequestSummary(truncate(requestSummary));
        entity.setResponseSummary(truncate(responseSummary));
        entity.setErrorMessage(truncate(errorMessage));
        entity.setSessionId(sessionId);
        entity.setCreateTime(LocalDateTime.now());
        try {
            writer.execute(() -> insertQuietly(entity, tool.getId(), success));
        } catch (RuntimeException e) {
            // DiscardPolicy 下不会走到这里，保留兜底分支
            log.debug("个人工具日志队列已满，丢弃一条记录 tool={}", tool.getToolCode());
        }
    }

    /** 分页查询当前用户的调用日志 */
    public PageResult<PersonalToolCallLog> list(String toolCode, Boolean success, int page, int size) {
        Long userId = currentUserId();
        int pageNo = Math.max(page, 1);
        int pageSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
        QueryWrapper<PersonalToolCallLog> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId);
        if (toolCode != null && !toolCode.isBlank()) {
            wrapper.eq("tool_code", toolCode.trim());
        }
        if (success != null) {
            wrapper.eq("success", success ? 1 : 0);
        }
        wrapper.orderByDesc("create_time").orderByDesc("id");
        Page<PersonalToolCallLog> result = logMapper.selectPage(new Page<>(pageNo, pageSize), wrapper);
        return new PageResult<>(pageNo, pageSize, result.getTotal(), result.getRecords());
    }

    /** 异步任务：先写日志，再更新工具统计；任一步失败只记日志 */
    private void insertQuietly(PersonalToolCallLog entity, Long toolId, boolean success) {
        try {
            logMapper.insert(entity);
        } catch (RuntimeException e) {
            log.warn("个人工具日志落库失败 tool={}: {}", entity.getToolCode(), e.getMessage());
        }
        try {
            UpdateWrapper<PersonalTool> update = new UpdateWrapper<>();
            update.eq("id", toolId)
                    .setSql("call_count = call_count + 1")
                    .set("last_call_time", LocalDateTime.now())
                    .set("last_call_success", success ? 1 : 0);
            toolMapper.update(null, update);
        } catch (RuntimeException e) {
            log.warn("个人工具统计更新失败 toolId={}: {}", toolId, e.getMessage());
        }
    }

    private Long currentUserId() {
        Long userId = CurrentUserHolder.getUserId();
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        return userId;
    }

    private String truncate(String text) {
        if (text == null) {
            return null;
        }
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() <= MAX_TEXT_CHARS ? flat : flat.substring(0, MAX_TEXT_CHARS);
    }
}
