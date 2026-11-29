package com.recruit.task.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.auth.CurrentUser;
import com.recruit.common.BusinessException;
import com.recruit.task.dto.AsyncTaskStatus;
import com.recruit.task.dto.AsyncTaskType;
import com.recruit.task.dto.AsyncTaskVO;
import com.recruit.task.entity.AsyncTask;
import com.recruit.task.mapper.AsyncTaskMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/**
 * AsyncTaskService 单元测试：提交-执行-成功/失败状态流转、用户隔离。
 * 使用内存 Map 模拟 Mapper，不依赖数据库。
 */
@ExtendWith(MockitoExtension.class)
class AsyncTaskServiceTest {

    @Mock private AsyncTaskMapper taskMapper;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<Long, AsyncTask> store = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();

    private AsyncTaskService service;

    @BeforeEach
    void setUp() {
        service = new AsyncTaskService(taskMapper, objectMapper);
        when(taskMapper.insert(any(AsyncTask.class))).thenAnswer(invocation -> {
            AsyncTask task = invocation.getArgument(0);
            task.setId(sequence.incrementAndGet());
            store.put(task.getId(), task);
            return 1;
        });
        when(taskMapper.selectById(anyLong()))
                .thenAnswer(invocation -> store.get(invocation.getArgument(0, Long.class)));
        when(taskMapper.updateById(any(AsyncTask.class))).thenAnswer(invocation -> {
            AsyncTask task = invocation.getArgument(0);
            store.put(task.getId(), task);
            return 1;
        });
        when(taskMapper.selectOne(any())).thenReturn(null);
        loginAs(7L);
    }

    @AfterEach
    void tearDown() {
        service.shutdown();
        SecurityContextHolder.clearContext();
    }

    @Test
    void submit_successFlowUpdatesStatusAndResult() throws Exception {
        AsyncTaskVO submitted = service.submit(AsyncTaskType.RESUME_REPARSE, 3L, "重解析",
                () -> Map.of("parsed", true));

        AsyncTaskVO finished = awaitStatus(submitted.getId(), AsyncTaskStatus.SUCCESS.name());

        assertThat(finished.getProgress()).isEqualTo(100);
        assertThat(finished.getResult()).isNotNull();
        assertThat(finished.getResult().get("parsed").asBoolean()).isTrue();
        assertThat(finished.getFinishTime()).isNotNull();
    }

    @Test
    void submit_businessFailureMarksFailed() throws Exception {
        AsyncTaskVO submitted = service.submit(AsyncTaskType.MATCH_RUN, 9L, "匹配",
                () -> { throw new BusinessException("岗位不存在"); });

        AsyncTaskVO finished = awaitStatus(submitted.getId(), AsyncTaskStatus.FAILED.name());

        assertThat(finished.getErrorMessage()).contains("岗位不存在");
    }

    @Test
    void get_otherUserTaskIsForbidden() {
        AsyncTaskVO submitted = service.submit(AsyncTaskType.MAIL_SYNC, 1L, "同步", () -> "ok");
        loginAs(8L);

        assertThatThrownBy(() -> service.get(submitted.getId()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无权访问");
    }

    private AsyncTaskVO awaitStatus(Long taskId, String expected) throws Exception {
        long deadline = System.currentTimeMillis() + 3000L;
        String status = null;
        while (System.currentTimeMillis() < deadline) {
            AsyncTaskVO vo = service.get(taskId);
            status = vo.getStatus();
            if (expected.equals(status)) {
                return vo;
            }
            Thread.sleep(20L);
        }
        throw new AssertionError("任务未在预期时间内进入状态 " + expected + "，当前：" + status);
    }

    private void loginAs(Long userId) {
        CurrentUser user = new CurrentUser(userId, "tester", "USER");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
