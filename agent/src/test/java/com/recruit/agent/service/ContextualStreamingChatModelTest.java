package com.recruit.agent.service;

import com.recruit.auth.CurrentUser;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.tool.support.AgentQueryContext;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 复现并回归"流式对话中工具拿不到登录身份"的问题。
 * <p>
 * 故障现象：邮箱已绑定，但聊天时 Agent 回答"请先登录邮箱账户"。
 * 根因：流式模型在 HTTP 回调线程执行工具，ThreadLocal 里的 SecurityContext 丢失，
 * 工具内的 CurrentUserHolder 取到 null，返回 401。
 * <p>
 * 本测试用"在子线程回调"的假模型模拟真实客户端线程，验证
 * {@link ContextualStreamingChatModel} 能把登录身份带到回调线程。
 */
class ContextualStreamingChatModelTest {

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        AgentQueryContext.clear();
    }

    @Test
    @DisplayName("流式回调线程内可以拿到登录用户（修复前为 null）")
    void callbackThreadSeesLoginUser() throws Exception {
        loginAs(7L, "tester");

        AtomicLong partialUserId = new AtomicLong(-1L);
        AtomicLong completeUserId = new AtomicLong(-1L);
        CountDownLatch done = new CountDownLatch(1);

        ContextualStreamingChatModel.wrap(callbackOnNewThread())
                .chat(request(), new StreamingChatResponseHandler() {
                    @Override
                    public void onPartialResponse(String text) {
                        partialUserId.set(CurrentUserHolder.getUserId());
                    }

                    @Override
                    public void onCompleteResponse(ChatResponse response) {
                        completeUserId.set(CurrentUserHolder.getUserId());
                        done.countDown();
                    }

                    @Override
                    public void onError(Throwable error) {
                        done.countDown();
                    }
                });

        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(partialUserId.get()).isEqualTo(7L);
        assertThat(completeUserId.get()).isEqualTo(7L);
    }

    @Test
    @DisplayName("回调线程可通过兜底查询拿到本轮问题与会话 id（评测日志/SSE 事件依赖）")
    void callbackThreadResolvesQueryContextFallback() throws Exception {
        loginAs(7L, "tester");
        AgentQueryContext.set(7L, 88L, "我有几个邮箱？", null);

        AtomicReference<String> query = new AtomicReference<>();
        AtomicReference<Long> sessionId = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);

        ContextualStreamingChatModel.wrap(callbackOnNewThread())
                .chat(request(), new StreamingChatResponseHandler() {
                    @Override
                    public void onPartialResponse(String text) {
                        // 忽略
                    }

                    @Override
                    public void onCompleteResponse(ChatResponse response) {
                        query.set(AgentQueryContext.get());
                        sessionId.set(AgentQueryContext.getSessionId());
                        done.countDown();
                    }

                    @Override
                    public void onError(Throwable error) {
                        done.countDown();
                    }
                });

        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(query.get()).isEqualTo("我有几个邮箱？");
        assertThat(sessionId.get()).isEqualTo(88L);
    }

    @Test
    @DisplayName("回调使用包装那一刻的身份快照，不会误用调用线程后来切换的身份")
    void callbackUsesSnapshotFromWrapTime() throws Exception {
        loginAs(7L, "tester");
        StreamingChatModel wrapped = ContextualStreamingChatModel.wrap(callbackOnNewThread());

        // 模拟包装之后、回调之前调用线程切换成了另一个用户（如并发请求复用线程）
        loginAs(9L, "another");

        AtomicLong callbackUserId = new AtomicLong(-1L);
        CountDownLatch done = new CountDownLatch(1);
        wrapped.chat(request(), new StreamingChatResponseHandler() {
            @Override
            public void onPartialResponse(String text) {
                // 忽略
            }

            @Override
            public void onCompleteResponse(ChatResponse response) {
                callbackUserId.set(CurrentUserHolder.getUserId());
                done.countDown();
            }

            @Override
            public void onError(Throwable error) {
                done.countDown();
            }
        });

        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        // 回调内用包装时的快照（7），不回读调用线程后来的身份（9）
        assertThat(callbackUserId.get()).isEqualTo(7L);
        // 调用线程自身身份没有被回调改写
        assertThat(CurrentUserHolder.getUserId()).isEqualTo(9L);
    }

    @Test
    @DisplayName("发起对话时本就未登录：回调线程身份为 null，工具会返回明确的未登录错误")
    void missingIdentityDegradesToNull() throws Exception {
        SecurityContextHolder.clearContext();

        AtomicReference<Object> callbackUserId = new AtomicReference<>("unset");
        CountDownLatch done = new CountDownLatch(1);
        ContextualStreamingChatModel.wrap(callbackOnNewThread())
                .chat(request(), new StreamingChatResponseHandler() {
                    @Override
                    public void onPartialResponse(String text) {
                        // 忽略
                    }

                    @Override
                    public void onCompleteResponse(ChatResponse response) {
                        callbackUserId.set(CurrentUserHolder.getUserId());
                        done.countDown();
                    }

                    @Override
                    public void onError(Throwable error) {
                        done.countDown();
                    }
                });

        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(callbackUserId.get()).isNull();
    }

    // ---------------- 测试辅助 ----------------

    /** 模拟真实模型客户端：回调发生在另一个线程（OkHttp Dispatcher 线程的等价场景） */
    private StreamingChatModel callbackOnNewThread() {
        return new StreamingChatModel() {
            @Override
            public void doChat(ChatRequest request, StreamingChatResponseHandler handler) {
                Thread thread = new Thread(() -> {
                    handler.onPartialResponse("您有 1 个已绑定邮箱");
                    handler.onCompleteResponse(ChatResponse.builder()
                            .aiMessage(AiMessage.from("您有 1 个已绑定邮箱"))
                            .build());
                }, "model-callback-thread");
                thread.setDaemon(true);
                thread.start();
            }
        };
    }

    private ChatRequest request() {
        return ChatRequest.builder()
                .messages(List.of(UserMessage.from("我有几个邮箱？")))
                .build();
    }

    /** 构造与 JwtAuthFilter 一致的认证对象（principal 必须是 CurrentUser） */
    private void loginAs(Long userId, String username) {
        CurrentUser user = new CurrentUser(userId, username, "USER");
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                user, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
