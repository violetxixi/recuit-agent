package com.recruit.tool.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.auth.CurrentUser;
import com.recruit.common.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AgentToolExecutor 单元测试：统一 JSON、业务异常透出、可重试异常重试、超时、登录身份透传。
 * 使用真实线程池（daemon 线程），每个用例结束关闭，不依赖数据库与模型。
 */
class AgentToolExecutorTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private AgentToolExecutor executor;

    @BeforeEach
    void setUp() {
        executor = new AgentToolExecutor(objectMapper);
    }

    @AfterEach
    void tearDown() {
        executor.shutdown();
        SecurityContextHolder.clearContext();
    }

    @Test
    void execute_success_wrapsData() throws Exception {
        String json = executor.execute("demo", 5, 1, () -> Map.of("value", 1));

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isTrue();
        assertThat(node.get("data").get("value").asInt()).isEqualTo(1);
    }

    @Test
    void execute_businessException_returnsReadableMessageWithoutRetry() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        String json = executor.execute("demo", 5, 3, () -> {
            calls.incrementAndGet();
            throw new BusinessException("参数不合法");
        });

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isFalse();
        assertThat(node.get("message").asText()).isEqualTo("参数不合法");
        // 业务异常不是瞬时故障，不应重试
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void execute_transientDatabaseFailure_retriesThenSucceeds() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        String json = executor.execute("demo", 5, 2, () -> {
            if (calls.incrementAndGet() == 1) {
                throw new DataAccessResourceFailureException("db down");
            }
            return "ok";
        });

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isTrue();
        assertThat(node.get("data").asText()).isEqualTo("ok");
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void execute_timeout_returnsTimeoutMessage() throws Exception {
        String json = executor.execute("slow", 1, 1, () -> {
            try {
                Thread.sleep(3000L);
            } catch (InterruptedException e) {
                // 超时后执行线程会被 cancel 中断，这里恢复中断标记即可
                Thread.currentThread().interrupt();
            }
            return "late";
        });

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isFalse();
        assertThat(node.get("message").asText()).contains("超时");
    }

    @Test
    void execute_disabledTool_isRejectedWithoutRunningAction() throws Exception {
        AgentToolExecutor disabledExecutor = new AgentToolExecutor(objectMapper, code -> false);
        AtomicInteger calls = new AtomicInteger();
        try {
            String json = disabledExecutor.execute("listMails", 5, 1, () -> {
                calls.incrementAndGet();
                return "should-not-run";
            });

            JsonNode node = objectMapper.readTree(json);
            assertThat(node.get("success").asBoolean()).isFalse();
            assertThat(node.get("message").asText()).contains("工具已停用");
            assertThat(calls.get()).isZero();
        } finally {
            disabledExecutor.shutdown();
        }
    }

    @Test
    void execute_propagatesSecurityContextToWorkerThread() throws Exception {
        CurrentUser me = new CurrentUser(7L, "tester", "USER");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(me, null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))));

        // 工具动作在池线程执行，必须能读到请求线程的登录身份
        String json = executor.execute("whoami", 5, 1, com.recruit.auth.CurrentUserHolder::getUserId);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isTrue();
        assertThat(node.get("data").asLong()).isEqualTo(7L);
    }
}
