package com.recruit.llm.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.BusinessException;
import com.recruit.common.Result;
import com.recruit.llm.dto.LlmChatRequest;
import com.recruit.llm.dto.LlmChatResponse;
import com.recruit.llm.service.LlmModelService;
import com.recruit.llm.stream.ChatStreamSink;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * LLM 对话接口：同步返回 + SSE 流式返回。
 * <p>
 * 路径前缀（含 context-path）：/recruit/llm
 * <ul>
 *   <li>POST /chat：同步返回 { sessionId, reply }（保留兼容）</li>
 *   <li>POST /chat/stream：SSE 流式返回，事件顺序 meta → token... → done | error</li>
 *   <li>GET /chat/stream/demo：本地验证流式链路（可配置分片数/每片间隔）</li>
 * </ul>
 * 流式线程使用独立有界线程池；SecurityContext 从请求线程复制到工作线程，
 * 因为对话落库（ConversationService）依赖 CurrentUserHolder。
 */
@RestController
@RequestMapping("/llm")
public class LlmChatController {

    private static final Logger log = LoggerFactory.getLogger(LlmChatController.class);

    /** 单条流最长 15 分钟：与前端等待上限、模型多次工具调用的总耗时匹配 */
    private static final long STREAM_TIMEOUT_MS = 15 * 60 * 1000L;
    /** 心跳间隔：长时间工具调用期间没有 token，定期发 SSE 注释避免代理（Nginx/Cloudflare）判定空闲超时 */
    private static final long HEARTBEAT_SECONDS = 15;

    private final LlmModelService service;
    private final ThreadPoolTaskExecutor streamExecutor;
    private final ScheduledExecutorService heartbeatExecutor;
    private final ObjectMapper objectMapper;

    public LlmChatController(LlmModelService service,
                             @Qualifier("chatStreamExecutor") ThreadPoolTaskExecutor streamExecutor,
                             @Qualifier("chatStreamHeartbeat") ScheduledExecutorService heartbeatExecutor,
                             ObjectMapper objectMapper) {
        this.service = service;
        this.streamExecutor = streamExecutor;
        this.heartbeatExecutor = heartbeatExecutor;
        this.objectMapper = objectMapper;
    }

    /** 同步对话（保留旧客户端兼容）；返回 { sessionId, reply } */
    @PostMapping("/chat")
    public Result<LlmChatResponse> chat(@Valid @RequestBody LlmChatRequest request) {
        return Result.success(service.chat(request));
    }

    /**
     * SSE 流式对话。
     * <p>
     * 响应头显式关闭缓存/压缩，并告知 Nginx 不要缓冲（X-Accel-Buffering），
     * 保证 token 生成后立即到达前端。
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(@Valid @RequestBody LlmChatRequest request, HttpServletResponse response) {
        prepareSseResponse(response);
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MS);
        SseChatStreamSink sink = new SseChatStreamSink(emitter, objectMapper);

        ScheduledFuture<?> heartbeat = heartbeatExecutor.scheduleAtFixedRate(
                sink::ping, HEARTBEAT_SECONDS, HEARTBEAT_SECONDS, TimeUnit.SECONDS);
        emitter.onCompletion(() -> {
            sink.markClosed();
            heartbeat.cancel(false);
        });
        emitter.onTimeout(() -> {
            sink.markClosed();
            heartbeat.cancel(false);
            sink.finish();
        });
        emitter.onError(e -> {
            sink.markClosed();
            heartbeat.cancel(false);
        });

        // 工作线程没有请求线程的 SecurityContext；对话落库需要当前用户，必须显式复制
        SecurityContext context = SecurityContextHolder.getContext();
        try {
            streamExecutor.execute(() -> {
                SecurityContextHolder.setContext(context);
                try {
                    service.chatStream(request, sink);
                } catch (Exception e) {
                    log.warn("流式对话失败: {}", e.getMessage());
                    sink.error(friendlyMessage(e));
                } finally {
                    SecurityContextHolder.clearContext();
                    if (!sink.isFinished()) {
                        sink.finish();
                    }
                }
            });
        } catch (TaskRejectedException e) {
            // 线程池有界队列已满：快速失败，避免请求无限堆积
            sink.error("当前流式对话并发已满，请稍后重试");
        }
        return emitter;
    }

    /**
     * 流式链路自测端点（不调用模型）：按指定分片数与间隔返回示例文本。
     * 用于验证前端解析完整性、顺序性与首屏渲染性能；参数已做上限保护。
     */
    @GetMapping(value = "/chat/stream/demo", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter demo(@RequestParam(defaultValue = "24") int chunks,
                           @RequestParam(defaultValue = "120") long delayMs,
                           HttpServletResponse response) {
        prepareSseResponse(response);
        SseEmitter emitter = new SseEmitter(60_000L);
        SseChatStreamSink sink = new SseChatStreamSink(emitter, objectMapper);
        int total = Math.max(1, Math.min(chunks, 200));
        long delay = Math.max(0, Math.min(delayMs, 2_000));
        String text = "这是用于验证 SSE 流式输出的示例文本。前端应逐片渲染、顺序正确，"
                + "并在停止生成时中断读取。通过调整 chunks 与 delayMs 可模拟不同返回速度。";

        streamExecutor.execute(() -> {
            try {
                int size = Math.max(1, (text.length() + total - 1) / total);
                for (int i = 0; i < text.length(); i += size) {
                    if (sink.cancelled()) {
                        return;
                    }
                    sink.token(text.substring(i, Math.min(text.length(), i + size)));
                    Thread.sleep(delay);
                }
                sink.done(null, text);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                sink.error("示例流已中断");
            } catch (Exception e) {
                sink.error("示例流发送失败");
            }
        });
        return emitter;
    }

    /** SSE 响应头：禁缓存、保持长连接、禁止代理缓冲/压缩 */
    private void prepareSseResponse(HttpServletResponse response) {
        response.setContentType("text/event-stream;charset=UTF-8");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache");
        response.setHeader(HttpHeaders.CONNECTION, "keep-alive");
        // Nginx 默认会缓冲代理响应，必须显式关闭，否则 chunk 会攒够缓冲区才下发
        response.setHeader("X-Accel-Buffering", "no");
    }

    private String friendlyMessage(Throwable e) {
        if (e instanceof BusinessException && e.getMessage() != null) {
            return e.getMessage();
        }
        return "流式对话失败，请稍后重试或切换模型。";
    }

    /**
     * SseEmitter 适配器：把 token/完成/错误写成 SSE 事件。
     * <p>
     * closed 表示连接已断开（发送失败/超时/取消）；finished 表示业务上已经正常 done/error。
     * cancelled = closed && !finished，用于区分"用户主动中断"与"正常结束"。
     */
    private static final class SseChatStreamSink implements ChatStreamSink {

        private final SseEmitter emitter;
        private final ObjectMapper objectMapper;
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private final AtomicBoolean finished = new AtomicBoolean(false);
        /**
         * 串行化所有对 {@link SseEmitter} 的写操作。
         * <p>
         * token/tool 事件由模型回调线程推送，心跳 ping 由调度线程推送，两个线程可能同时写同一个
         * SseEmitter；并发写可能抛异常被当成"连接断开"永久置 closed，从而丢掉后续的 done 事件，
         * 前端就会表现为「停止生成」按钮常驻、输入框禁用。这里统一加锁，避免误判。
         */
        private final Object sendLock = new Object();

        private SseChatStreamSink(SseEmitter emitter, ObjectMapper objectMapper) {
            this.emitter = emitter;
            this.objectMapper = objectMapper;
        }

        @Override
        public void meta(Long sessionId) {
            if (sessionId == null) {
                return;
            }
            send("meta", Map.of("sessionId", sessionId));
        }

        @Override
        public void token(String text) {
            send("token", Map.of("text", text == null ? "" : text));
        }

        @Override
        public void done(Long sessionId, String reply) {
            // 先标记完成，再发送：避免 complete() 触发 onCompletion 后被误判为用户取消
            finished.set(true);
            java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
            payload.put("sessionId", sessionId);
            payload.put("reply", reply);
            // 终止事件即使此前被误标为 closed 也再尝试发送一次，保证前端一定能收到结束信号
            sendTerminal("done", payload);
            finish();
        }

        @Override
        public void error(String message) {
            finished.set(true);
            sendTerminal("error", Map.of("message", message == null ? "生成失败" : message));
            finish();
        }

        @Override
        public void toolStart(String toolCode) {
            send("tool_start", Map.of("toolCode", toolCode == null ? "" : toolCode));
        }

        @Override
        public void toolEnd(String toolCode, boolean success, long elapsedMs) {
            java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
            payload.put("toolCode", toolCode == null ? "" : toolCode);
            payload.put("success", success);
            payload.put("elapsedMs", elapsedMs);
            send("tool_end", payload);
        }

        @Override
        public void confirmRequired(String pendingActionId, String toolCode, String title,
                                    String target, String message) {
            java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
            payload.put("pendingActionId", pendingActionId);
            payload.put("toolCode", toolCode);
            payload.put("title", title);
            payload.put("target", target);
            payload.put("message", message);
            send("confirm_required", payload);
        }

        @Override
        public boolean cancelled() {
            return closed.get() && !finished.get();
        }

        boolean isFinished() {
            return finished.get();
        }

        void markClosed() {
            closed.set(true);
        }

        /** 结束 SSE 连接；连接已断开/已结束时 complete 可能抛异常，吞掉避免污染日志 */
        void finish() {
            synchronized (sendLock) {
                try {
                    emitter.complete();
                } catch (Exception ignore) {
                    // 已关闭的连接重复 complete 无意义
                }
            }
        }

        /** 心跳注释：SSE 注释行不会触发前端 message 事件，仅用于保活 */
        void ping() {
            synchronized (sendLock) {
                if (closed.get() || finished.get()) {
                    return;
                }
                try {
                    emitter.send(SseEmitter.event().comment("ping"));
                } catch (Exception e) {
                    closed.set(true);
                }
            }
        }

        private void send(String event, Object data) {
            sendInternal(event, data, false);
        }

        /**
         * 终止事件（done/error）专用：即使先前因瞬时发送失败被标记为 closed，也再尝试一次。
         * <p>
         * 误判为"已断开"时如果直接丢弃 done，前端将永远等不到结束事件，
         * 只能刷新页面才能恢复；强制补发可以把这种概率降到最低（真正断开时发送失败会被静默吞掉）。
         */
        private void sendTerminal(String event, Object data) {
            sendInternal(event, data, true);
        }

        private void sendInternal(String event, Object data, boolean force) {
            synchronized (sendLock) {
                if (!force && closed.get()) {
                    return;
                }
                try {
                    emitter.send(SseEmitter.event()
                            .name(event)
                            .data(objectMapper.writeValueAsString(data)));
                } catch (Exception e) {
                    // 客户端断开或连接已关闭：标记后静默忽略，避免刷错误日志
                    closed.set(true);
                }
            }
        }
    }
}
