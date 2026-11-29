package com.recruit.tool.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Agent 工具统一执行器：超时控制、失败重试、异常兜底与统一 JSON 返回。
 * <p>
 * 与 {@code MailboxTools} 保持一致的工具返回协议（模型据此判断成功与否）：
 * <pre>
 * 成功：{ "success": true,  "data": { ... } }
 * 失败：{ "success": false, "message": "可读错误原因" }
 * </pre>
 * 设计要点：
 * <ul>
 *   <li><b>线程隔离</b>：工具动作提交到专用有界线程池执行，避免慢查询/模型识别拖住模型调用线程；
 *       线程池满时直接返回"队列繁忙"，绝不阻塞对话；</li>
 *   <li><b>超时控制</b>：{@code future.get(timeout)} 到点即取消，返回可读超时提示；</li>
 *   <li><b>失败重试</b>：仅对"可重试异常"（数据库访问异常、超时）重试，且重试次数由调用方指定；
 *       <b>写操作必须传 maxAttempts=1</b>——超时后无法确认是否已落库，重试可能产生重复副作用；</li>
 *   <li><b>身份透传</b>：工具动作在池线程执行，必须把当前线程的 {@link SecurityContext} 复制过去，
 *       否则 Service 内的 {@code CurrentUserHolder.getUserId()} 会拿到 null（表现为未登录）；</li>
 *   <li><b>异常兜底</b>：任何异常都转成结构化错误返回给模型，不让工具抛出导致整轮对话失败。</li>
 * </ul>
 * 注意：JDBC 查询超时后底层语句可能仍在执行，这里只能取消等待，不能真正中断数据库操作，
 * 因此所有工具的超时时间都按"明显超过正常耗时"设置，避免误判。
 */
@Component
public class AgentToolExecutor {

    private static final Logger log = LoggerFactory.getLogger(AgentToolExecutor.class);

    /** 工具执行专用线程数：工具以短查询为主，4 个足够，且与邮件分类线程池彼此隔离 */
    private static final int POOL_SIZE = 4;
    /** 等待队列：超出后直接拒绝（返回"队列繁忙"），防止对话请求堆积 */
    private static final int QUEUE_CAPACITY = 64;
    /** 重试退避基数（毫秒），按尝试次数线性递增，避免瞬时抖动立刻重试 */
    private static final long RETRY_BACKOFF_MS = 100L;

    private final ExecutorService executor;
    private final ObjectMapper objectMapper;
    /** 工具启用开关：停用的工具直接拒绝执行，避免任何绕过 enabled 的调用路径 */
    private final ToolSwitch toolSwitch;
    /** 评测日志：每次调用异步落库（可为 null，仅测试场景） */
    private final com.recruit.eval.service.ToolCallLogService logService;
    /** 写操作确认门禁（可为 null：仅测试场景直接执行） */
    private final ToolConfirmationService confirmationService;

    /** 测试用构造：默认全部启用、不记录评测日志、不启用确认门禁 */
    public AgentToolExecutor(ObjectMapper objectMapper) {
        this(objectMapper, toolCode -> true, null);
    }

    /** 测试用构造：可指定开关实现，不记录评测日志、不启用确认门禁 */
    public AgentToolExecutor(ObjectMapper objectMapper, ToolSwitch toolSwitch) {
        this(objectMapper, toolSwitch, null);
    }

    /** 测试用构造：不启用确认门禁 */
    public AgentToolExecutor(ObjectMapper objectMapper, ToolSwitch toolSwitch,
                             com.recruit.eval.service.ToolCallLogService logService) {
        this(objectMapper, toolSwitch, logService, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AgentToolExecutor(ObjectMapper objectMapper, ToolSwitch toolSwitch,
                             com.recruit.eval.service.ToolCallLogService logService,
                             ToolConfirmationService confirmationService) {
        this.objectMapper = objectMapper;
        this.toolSwitch = toolSwitch;
        this.logService = logService;
        this.confirmationService = confirmationService;
        this.executor = new ThreadPoolExecutor(
                POOL_SIZE, POOL_SIZE, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(QUEUE_CAPACITY),
                runnable -> {
                    Thread thread = new Thread(runnable, "agent-tool");
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    /**
     * 执行一个工具动作并返回统一 JSON。
     *
     * @param toolName       工具名（用于日志定位，建议与 {@code @Tool(name)} 一致）
     * @param timeoutSeconds 单次尝试超时秒数（至少 1 秒）
     * @param maxAttempts    最大尝试次数（读操作可传 2，写操作必须传 1）
     * @param action         实际业务动作，返回值会被序列化到 data 字段
     * @return 成功/失败统一 JSON 字符串
     */
    public String execute(String toolName, int timeoutSeconds, int maxAttempts, Supplier<Object> action) {
        // 只读工具/无参数工具不需要参数签名，走空签名重载
        return execute(toolName, null, timeoutSeconds, maxAttempts, action);
    }

    /**
     * 带参数签名的执行入口（写操作必须使用）。
     * <p>
     * 参数签名用于区分"同一工具的不同目标"：例如批量标记两封邮件已读时，
     * 必须生成两张待确认卡片，否则用户确认一次只会执行其中一封。
     *
     * @param actionKey 动作参数签名，如 "markMailRead:12"；无参数工具可为 null
     */
    public String execute(String toolName, String actionKey, int timeoutSeconds, int maxAttempts,
                          Supplier<Object> action) {
        // P1：启用开关前置校验——停用工具不执行任何业务逻辑，直接返回可读错误
        if (!toolSwitch.isEnabled(toolName)) {
            return disabled(toolName);
        }
        // P2：写操作确认门禁——未确认时登记待确认动作并返回 NEED_CONFIRM，不执行真实动作
        String gate = confirmationService == null ? null
                : confirmationService.gate(toolName, actionKey,
                        () -> executeApproved(toolName, timeoutSeconds, maxAttempts, action));
        if (gate != null) {
            return gate;
        }
        return doExecute(toolName, timeoutSeconds, maxAttempts, action);
    }

    /** 已确认重放：跳过确认门禁，但仍重新校验启停（管理台可能在等待期间停用工具） */
    private String executeApproved(String toolName, int timeoutSeconds, int maxAttempts,
                                   Supplier<Object> action) {
        return ToolConfirmationContext.runApproved(toolName, () -> {
            if (!toolSwitch.isEnabled(toolName)) {
                return disabled(toolName);
            }
            return doExecute(toolName, timeoutSeconds, maxAttempts, action);
        });
    }

    /** 停用工具的统一返回与审计 */
    private String disabled(String toolName) {
        log.warn("工具已停用，拒绝执行 tool={}", toolName);
        recordLog(toolName, AgentQueryContext.get(), false, 0L);
        return toJson(false, null, "工具已停用：" + toolName + "，请联系管理员在「工具管理」中启用后再试");
    }

    /** 真正执行工具：监听事件 + 超时/重试 + 审计日志 */
    private String doExecute(String toolName, int timeoutSeconds, int maxAttempts, Supplier<Object> action) {
        long start = System.currentTimeMillis();
        Long userId = currentUserIdQuietly();
        if (userId == null) {
            // 埋点：工具执行线程没有登录上下文（常见于流式模型回调线程未传递 SecurityContext）。
            // 这类情况工具内部会抛 401，单看业务报错很难定位，这里明确记录线程名便于排查。
            log.warn("工具执行线程缺少登录上下文 tool={}, thread={}，工具内用户校验将失败",
                    toolName, Thread.currentThread().getName());
        }
        // 本轮用户输入：用于评测看板标注"这次工具调用是否选对"
        String query = AgentQueryContext.get();
        AgentQueryContext.notifyToolStart(toolName);
        ToolOutcome outcome = run(toolName, timeoutSeconds, maxAttempts, action);
        long elapsed = System.currentTimeMillis() - start;
        AgentQueryContext.notifyToolEnd(toolName, outcome.success(), elapsed);
        // 统一审计日志：工具名、调用人、成功与否、耗时（P0 要求，便于追溯误调用与慢调用）
        if (outcome.success()) {
            log.info("工具调用完成 tool={}, userId={}, success=true, elapsed={}ms", toolName, userId, elapsed);
        } else {
            log.warn("工具调用完成 tool={}, userId={}, success=false, elapsed={}ms", toolName, userId, elapsed);
        }
        recordLog(toolName, query, outcome.success(), elapsed);
        return outcome.json();
    }

    /** 评测日志异步落库：任何异常都不影响工具返回 */
    private void recordLog(String toolName, String query, boolean success, long elapsedMs) {
        if (logService == null) {
            return;
        }
        try {
            logService.recordAsync(toolName, query, success, elapsedMs);
        } catch (RuntimeException e) {
            log.debug("工具调用日志提交失败 tool={}: {}", toolName, e.getMessage());
        }
    }

    /** 执行主体：超时 + 可重试异常重试，返回结果与成功标记（审计日志在外层统一输出） */
    private ToolOutcome run(String toolName, int timeoutSeconds, int maxAttempts,
                            Supplier<Object> action) {
        int timeout = Math.max(1, timeoutSeconds);
        int attempts = Math.max(1, maxAttempts);
        // 在调用线程（请求线程）抓取 SecurityContext，供池线程执行时还原登录身份
        SecurityContext context = SecurityContextHolder.getContext();

        for (int attempt = 1; attempt <= attempts; attempt++) {
            Future<Object> future;
            try {
                future = executor.submit(contextual(context, action));
            } catch (RejectedExecutionException e) {
                log.warn("工具执行队列已满 tool={}", toolName);
                return new ToolOutcome(false, toJson(false, null, "工具执行队列繁忙，请稍后重试"));
            }

            Object data;
            try {
                data = future.get(timeout, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                future.cancel(true);
                if (attempt < attempts && backoff(attempt)) {
                    log.warn("工具执行超时，准备重试 tool={}, attempt={}/{}, timeout={}s",
                            toolName, attempt, attempts, timeout);
                    continue;
                }
                log.warn("工具执行超时 tool={}, timeout={}s, attempts={}", toolName, timeout, attempts);
                return new ToolOutcome(false,
                        toJson(false, null, "工具执行超时（" + timeout + " 秒），请稍后重试或缩小查询范围"));
            } catch (InterruptedException e) {
                future.cancel(true);
                Thread.currentThread().interrupt();
                return new ToolOutcome(false, toJson(false, null, "工具调用被中断，请稍后重试"));
            } catch (ExecutionException e) {
                Throwable cause = e.getCause() == null ? e : e.getCause();
                if (isRetryable(cause) && attempt < attempts && backoff(attempt)) {
                    log.warn("工具执行失败，准备重试 tool={}, attempt={}/{}, error={}",
                            toolName, attempt, attempts, cause.toString());
                    continue;
                }
                return failure(toolName, cause);
            }

            return new ToolOutcome(true, toJson(true, data, null));
        }
        // 理论不可达（循环内已 return），兜底避免编译告警
        return new ToolOutcome(false, toJson(false, null, "工具执行失败，请稍后重试"));
    }

    /** 读取当前用户 id 仅用于审计日志；未登录或上下文异常时返回 null，不能影响工具执行 */
    private Long currentUserIdQuietly() {
        try {
            return CurrentUserHolder.getUserId();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 工具调用的最终结果：success 用于审计，json 直接回传给模型 */
    private record ToolOutcome(boolean success, String json) {
    }

    /** 包装工具动作：把请求线程的 SecurityContext 复制到池线程，执行完立即清理，避免线程复用时串号 */
    private Callable<Object> contextual(SecurityContext context, Supplier<Object> action) {
        return () -> {
            SecurityContextHolder.setContext(context);
            try {
                return action.get();
            } finally {
                SecurityContextHolder.clearContext();
            }
        };
    }

    /** 仅数据库访问类异常可重试；业务异常/空指针等重试无意义，直接返回 */
    private boolean isRetryable(Throwable cause) {
        return cause instanceof DataAccessException;
    }

    /** 线性退避；被中断时返回 false，调用方应终止重试 */
    private boolean backoff(int attempt) {
        try {
            Thread.sleep(RETRY_BACKOFF_MS * attempt);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** 异常 → 结构化错误：业务异常原样透出，数据库异常给通用提示，其余记堆栈但不暴露细节 */
    private ToolOutcome failure(String toolName, Throwable cause) {
        if (cause instanceof BusinessException businessException) {
            log.warn("工具业务失败 tool={}, message={}", toolName, businessException.getMessage());
            return new ToolOutcome(false, toJson(false, null, businessException.getMessage()));
        }
        if (cause instanceof DataAccessException) {
            log.error("工具执行数据库异常 tool={}", toolName, cause);
            return new ToolOutcome(false, toJson(false, null, "数据库暂时不可用，请稍后重试"));
        }
        log.error("工具执行异常 tool={}", toolName, cause);
        return new ToolOutcome(false, toJson(false, null, "工具执行失败，请稍后重试"));
    }

    private String toJson(boolean success, Object data, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", success);
        if (success) {
            body.put("data", data);
        } else {
            body.put("message", message);
        }
        try {
            return objectMapper.writeValueAsString(body);
        } catch (Exception e) {
            log.error("工具结果序列化失败", e);
            return "{\"success\":false,\"message\":\"结果序列化失败\"}";
        }
    }
}
