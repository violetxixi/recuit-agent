package com.recruit.app.service;

import com.recruit.common.exception.BizException;
import com.recruit.domain.dto.BatchDtos;
import com.recruit.domain.dto.MatchDtos;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * 批量匹配：登记异步任务后逐份执行，进度回写任务中心。
 */
@Slf4j
@Service
public class MatchBatchService {

    private final MatchService matchService;
    private final JobService jobService;
    private final TaskService taskService;
    private final AuditService auditService;
    private final Executor executor;

    public MatchBatchService(MatchService matchService, JobService jobService,
                             TaskService taskService, AuditService auditService,
                             @Qualifier("recruitExecutor") Executor executor) {
        this.matchService = matchService;
        this.jobService = jobService;
        this.taskService = taskService;
        this.auditService = auditService;
        this.executor = executor;
    }

    public BatchDtos.BatchMatchResult runBatch(BatchDtos.BatchMatchRequest request) {
        jobService.requireJob(request.jobId());
        int total = request.resumeIds() == null ? 0 : request.resumeIds().size();
        if (total == 0) {
            throw new BizException(com.recruit.common.exception.ErrorCode.BAD_REQUEST, "请选择要匹配的简历");
        }
        String idempotencyKey = "match-batch-" + request.jobId() + "-" + System.currentTimeMillis();
        var task = taskService.create("MATCH", "JOB", request.jobId(), idempotencyKey,
                Map.of("count", total));
        List<Long> resumeIds = List.copyOf(request.resumeIds());
        executor.execute(() -> {
            taskService.markRunning(task.getId());
            int done = 0;
            int failed = 0;
            for (Long resumeId : resumeIds) {
                try {
                    matchService.run(new MatchDtos.MatchRunRequest(List.of(resumeId), request.jobId(),
                            request.force()));
                } catch (Exception e) {
                    failed++;
                    log.warn("批量匹配失败 resumeId={}: {}", resumeId, e.getMessage());
                }
                done++;
                taskService.updateProgress(task.getId(), done * 100 / total);
            }
            if (failed == total) {
                taskService.markFailed(task.getId(), "MATCH_BATCH_FAILED", "全部简历匹配失败");
            } else {
                taskService.markSuccess(task.getId());
            }
            auditService.record("MATCH", "BATCH_RUN", "JOB", String.valueOf(request.jobId()),
                    failed == total ? "FAILED" : "SUCCESS",
                    Map.of("total", total, "failed", failed), null);
        });
        return new BatchDtos.BatchMatchResult(task.getId(), task.getTaskNo(), total, task.getStatus());
    }
}
