package com.recruit.eval.service;

import com.recruit.auth.CurrentUser;
import com.recruit.common.BusinessException;
import com.recruit.eval.dto.EvalMetricsVO;
import com.recruit.eval.dto.ToolCallLogVO;
import com.recruit.eval.entity.ToolCallLog;
import com.recruit.eval.mapper.ToolCallLogMapper;
import com.recruit.task.entity.AsyncTask;
import com.recruit.task.mapper.AsyncTaskMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ToolCallLogService 单元测试：指标口径（准确率 / P95 / 写操作误触发率）与标注越权。
 * Mapper 全部 mock，不访问数据库。
 */
@ExtendWith(MockitoExtension.class)
class ToolCallLogServiceTest {

    private static final Long ME = 9L;

    @Mock private ToolCallLogMapper logMapper;
    @Mock private AsyncTaskMapper asyncTaskMapper;

    private ToolCallLogService service;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new CurrentUser(ME, "tester", "USER"), null, List.of()));
        service = new ToolCallLogService(logMapper, asyncTaskMapper);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        service.shutdown();
    }

    @Test
    void metrics_computesThreeCoreIndicators() {
        // 调用顺序：总数 → 已标注 → 标注正确 → 写调用 → 误触发
        when(logMapper.selectCount(any())).thenReturn(10L, 4L, 2L, 5L, 1L);
        LocalDateTime now = LocalDateTime.now();
        when(asyncTaskMapper.selectList(any())).thenReturn(List.of(
                task(now.minusSeconds(10), now),
                task(now.minusSeconds(20), now)));

        EvalMetricsVO metrics = service.metrics();

        assertThat(metrics.getToolCallTotal()).isEqualTo(10L);
        assertThat(metrics.getAnnotatedSamples()).isEqualTo(4L);
        assertThat(metrics.getCorrectSamples()).isEqualTo(2L);
        assertThat(metrics.getToolSelectionAccuracy()).isEqualTo(0.5D);
        assertThat(metrics.getWriteCallTotal()).isEqualTo(5L);
        assertThat(metrics.getWriteMisfireCount()).isEqualTo(1L);
        assertThat(metrics.getWriteMisfireRate()).isEqualTo(0.2D);
        assertThat(metrics.getLongTaskSampleCount()).isEqualTo(2L);
        assertThat(metrics.getLongTaskP95Ms()).isEqualTo(20_000L);
    }

    @Test
    void annotate_rejectsOtherUsersSample() {
        ToolCallLog log = log(1L, 100L, "listMails");
        when(logMapper.selectById(1L)).thenReturn(log);

        assertThatThrownBy(() -> service.annotate(1L, "listMails"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无权");
    }

    @Test
    void annotate_marksCorrectWhenExpectedEqualsActualTool() {
        ToolCallLog log = log(1L, ME, "listMails");
        when(logMapper.selectById(1L)).thenReturn(log);

        ToolCallLogVO vo = service.annotate(1L, "listMails");

        assertThat(vo.getAnnotated()).isTrue();
        assertThat(vo.getExpectedTool()).isEqualTo("listMails");
        assertThat(vo.getCorrect()).isTrue();
        verify(logMapper).updateById(any(ToolCallLog.class));
    }

    private AsyncTask task(LocalDateTime createTime, LocalDateTime finishTime) {
        AsyncTask task = new AsyncTask();
        task.setUserId(ME);
        task.setCreateTime(createTime);
        task.setFinishTime(finishTime);
        return task;
    }

    private ToolCallLog log(Long id, Long userId, String toolCode) {
        ToolCallLog log = new ToolCallLog();
        log.setId(id);
        log.setUserId(userId);
        log.setToolCode(toolCode);
        log.setWriteOperation(0);
        log.setSuccess(1);
        log.setElapsedMs(12L);
        log.setAnnotated(0);
        return log;
    }
}
