package com.recruit.personaltool.support;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.BusinessException;
import com.recruit.llm.service.AesEncryptor;
import com.recruit.personaltool.config.PersonalToolProperties;
import com.recruit.personaltool.dto.ParamDefinition;
import com.recruit.personaltool.entity.PersonalTool;
import com.recruit.personaltool.service.PersonalMcpServerService;
import com.recruit.personaltool.service.PersonalToolCallLogService;
import com.recruit.tool.support.AgentQueryContext;
import com.recruit.tool.support.PendingAction;
import com.recruit.tool.support.PendingActionRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 个人工具统一调度层。
 * <p>
 * 三类工具（HTTP / MCP / FUNCTION）共用同一个执行入口，统一完成：
 * <ol>
 *   <li>参数解析 + 类型校验 + 默认值填充（{@link ParamValidator}）；</li>
 *   <li>写操作确认门禁（{@link PendingActionRegistry}），未确认绝不执行；</li>
 *   <li>有界线程池 + 超时控制，慢接口不拖垮对话线程；</li>
 *   <li>异常归一化为 {@code {"success":false,"message":"..."}}；</li>
 *   <li>SSE 工具事件通知 + 异步调用日志（{@link PersonalToolCallLogService}）。</li>
 * </ol>
 * 返回协议与现有 Agent 工具完全一致：
 * <pre>
 * 成功：{"success":true,"data":...}
 * 失败：{"success":false,"message":"..."}
 * 待确认：{"success":false,"code":"NEED_CONFIRM","pendingActionId":"..."}
 * </pre>
 */
@Component
public class PersonalToolDispatcher {

    private static final Logger log = LoggerFactory.getLogger(PersonalToolDispatcher.class);

    /** 个人工具专用线程池：与业务工具线程池隔离，避免互相挤占 */
    private static final int POOL_SIZE = 4;
    private static final int QUEUE_CAPACITY = 64;
    /** 日志摘要最大长度 */
    private static final int SUMMARY_CHARS = 1000;

    private final PersonalToolRegistry registry;
    private final ParamValidator paramValidator;
    private final Map<String, PersonalToolHandler> handlers = new HashMap<>();
    private final ObjectMapper objectMapper;
    private final PendingActionRegistry pendingActionRegistry;
    private final PersonalToolCallLogService callLogService;
    private final PersonalMcpServerService mcpServerService;
    private final AesEncryptor aesEncryptor;
    private final PersonalToolProperties properties;
    private final ExecutorService executor;

    public PersonalToolDispatcher(PersonalToolRegistry registry,
                                  ParamValidator paramValidator,
                                  List<PersonalToolHandler> handlerList,
                                  ObjectMapper objectMapper,
                                  PendingActionRegistry pendingActionRegistry,
                                  PersonalToolCallLogService callLogService,
                                  PersonalMcpServerService mcpServerService,
                                  AesEncryptor aesEncryptor,
                                  PersonalToolProperties properties) {
        this.registry = registry;
        this.paramValidator = paramValidator;
        this.objectMapper = objectMapper;
        this.pendingActionRegistry = pendingActionRegistry;
        this.callLogService = callLogService;
        this.mcpServerService = mcpServerService;
        this.aesEncryptor = aesEncryptor;
        this.properties = properties;
        if (handlerList != null) {
            for (PersonalToolHandler handler : handlerList) {
                handlers.put(handler.type().toUpperCase(Locale.ROOT), handler);
            }
        }
        this.executor = new ThreadPoolExecutor(
                POOL_SIZE, POOL_SIZE, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(QUEUE_CAPACITY),
                runnable -> {
                    Thread thread = new Thread(runnable, "personal-tool");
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
     * Agent 调用入口：只允许调用当前用户已启用的工具。
     *
     * @param userId       当前登录用户（由调用方捕获，避免回调线程丢失上下文）
     * @param toolCode     工具编码
     * @param argumentsJson 模型生成参数 JSON（可为空）
     */
    public String execute(Long userId, String toolCode, String argumentsJson) {
        if (userId == null) {
            return error("请先登录后再使用个人工具");
        }
        PersonalTool tool = registry.findEnabled(userId, toolCode);
        if (tool == null) {
            return error("个人工具不存在或已停用：" + toolCode);
        }
        Map<String, Object> args;
        try {
            args = parseArgs(argumentsJson);
        } catch (BusinessException e) {
            return error(e.getMessage());
        }
        return executeInternal(userId, tool, args, false);
    }

    /**
     * 配置页测试入口：允许测试未启用的工具，跳过确认门禁。
     * <p>
     * 仍然执行参数校验与真实外部调用，便于用户在保存前验证配置是否正确。
     */
    public String executeForTest(PersonalTool tool, Map<String, Object> args) {
        if (tool == null) {
            return error("工具不存在");
        }
        return executeInternal(tool.getUserId(), tool, args == null ? new LinkedHashMap<>() : args, true);
    }

    /** 公共执行流程：校验参数 → 确认门禁 → 真正调用 */
    private String executeInternal(Long userId, PersonalTool tool, Map<String, Object> rawArgs,
                                   boolean skipConfirm) {
        Map<String, Object> args;
        try {
            List<ParamDefinition> definitions = paramValidator.parse(tool.getParamSchema());
            paramValidator.validateDefinitions(definitions);
            args = paramValidator.validate(definitions, rawArgs);
        } catch (BusinessException e) {
            return error(e.getMessage());
        }

        if (!skipConfirm && Integer.valueOf(1).equals(tool.getNeedConfirm())) {
            return requireConfirm(userId, tool, args);
        }
        return doExecute(userId, tool, args);
    }

    /** 写操作确认：登记待确认动作并返回 NEED_CONFIRM，不执行真实调用 */
    private String requireConfirm(Long userId, PersonalTool tool, Map<String, Object> args) {
        String actionKey = tool.getToolCode() + ":" + sha256(toJson(args));
        String title = "个人工具：" + tool.getToolName();
        String target = "工具编码：" + tool.getToolCode();
        String message = "该操作会执行外部写调用，请点击「确认执行」后生效";
        try {
            PendingAction action = pendingActionRegistry.createOrGet(
                    userId, AgentQueryContext.getSessionId(), tool.getToolCode(), actionKey,
                    title, target, message, () -> doExecute(userId, tool, args));
            AgentQueryContext.notifyConfirmRequired(action.id(), tool.getToolCode(), title, target, message);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("success", false);
            body.put("code", "NEED_CONFIRM");
            body.put("pendingActionId", action.id());
            body.put("tool", tool.getToolCode());
            body.put("title", title);
            body.put("target", target);
            body.put("message", message);
            return toJson(body);
        } catch (RuntimeException e) {
            log.warn("登记个人工具确认动作失败 tool={}: {}", tool.getToolCode(), e.getMessage());
            return error("登记确认动作失败，请稍后重试");
        }
    }

    /** 真正执行：工具事件 + 超时 + 异常归一化 + 异步日志 */
    private String doExecute(Long userId, PersonalTool tool, Map<String, Object> args) {
        long start = System.currentTimeMillis();
        Long sessionId = AgentQueryContext.getSessionId();
        String requestSummary = abbreviate(toJson(args));
        String code = tool.getToolCode();
        AgentQueryContext.notifyToolStart(code);

        Object data = null;
        Throwable failure = null;
        try {
            data = runWithTimeout(userId, tool, args);
        } catch (BusinessException e) {
            failure = e;
        } catch (RuntimeException e) {
            failure = e;
        }
        long elapsed = System.currentTimeMillis() - start;
        AgentQueryContext.notifyToolEnd(code, failure == null, elapsed);

        String responseJson;
        if (failure == null) {
            responseJson = success(data);
        } else if (failure instanceof BusinessException) {
            responseJson = error(failure.getMessage());
        } else {
            log.error("个人工具执行异常 tool={}", code, failure);
            responseJson = error("工具执行失败，请稍后重试");
        }
        recordLog(tool, sessionId, requestSummary,
                failure == null ? abbreviate(responseJson) : "工具执行失败",
                failure == null ? null : abbreviate(failure.getMessage()),
                failure == null, elapsed);
        return responseJson;
    }

    /** 有界线程池 + future 超时；超时后取消等待并返回可读提示 */
    private Object runWithTimeout(Long userId, PersonalTool tool, Map<String, Object> args) {
        long timeoutMs = resolveTimeout(tool);
        java.util.concurrent.Callable<Object> task = () -> invoke(userId, tool, args);
        Future<Object> future;
        try {
            future = executor.submit(task);
        } catch (RejectedExecutionException e) {
            throw new BusinessException("个人工具执行队列繁忙，请稍后重试");
        }
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new BusinessException("工具执行超时（" + timeoutMs + " 毫秒），请稍后重试或调大超时时间");
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new BusinessException("工具调用被中断");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            if (cause instanceof BusinessException businessException) {
                throw businessException;
            }
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new BusinessException("工具执行失败：" + cause.getMessage());
        }
    }

    /** 选择处理器并准备执行上下文（解密凭据、解析 MCP 服务器连接） */
    private Object invoke(Long userId, PersonalTool tool, Map<String, Object> args) {
        String type = tool.getToolType() == null ? "" : tool.getToolType().toUpperCase(Locale.ROOT);
        PersonalToolHandler handler = handlers.get(type);
        if (handler == null) {
            throw new BusinessException("不支持的个人工具类型：" + tool.getToolType());
        }
        String secret = decryptSecret(tool);
        McpServerConnection connection = null;
        if ("MCP".equals(type)) {
            Map<String, Object> config = ToolConfig.read(objectMapper, tool);
            Long serverId = asLong(config.get("serverId"));
            if (serverId == null) {
                throw new BusinessException("MCP 工具未配置服务器");
            }
            connection = mcpServerService.getConnection(userId, serverId);
        }
        return handler.execute(new PersonalToolExecution(userId, tool, args, secret, connection));
    }

    /** 凭据解密失败通常意味着 AES 密钥被改过：给出可操作提示，而不是抛底层堆栈 */
    private String decryptSecret(PersonalTool tool) {
        String cipher = tool.getSecretCipher();
        if (cipher == null || cipher.isBlank()) {
            return "";
        }
        try {
            return aesEncryptor.decrypt(cipher);
        } catch (RuntimeException e) {
            throw new BusinessException("工具凭据解密失败，请重新填写密钥");
        }
    }

    /** 超时优先级：工具配置 → 系统默认，统一收敛到 [1s, maxTimeoutMs] */
    private long resolveTimeout(PersonalTool tool) {
        int configured = tool.getTimeoutMs() == null
                ? properties.getDefaultTimeoutMs() : tool.getTimeoutMs();
        return Math.max(1000, Math.min(configured, properties.getMaxTimeoutMs()));
    }

    /** 日志异步落库：任何异常都不影响工具返回 */
    private void recordLog(PersonalTool tool, Long sessionId, String requestSummary,
                           String responseSummary, String errorMessage, boolean success, long elapsedMs) {
        if (callLogService == null || !properties.isCallLogEnabled()) {
            return;
        }
        try {
            callLogService.recordAsync(tool, sessionId, requestSummary, responseSummary,
                    errorMessage, success, elapsedMs);
        } catch (RuntimeException e) {
            log.debug("个人工具调用日志提交失败 tool={}: {}", tool.getToolCode(), e.getMessage());
        }
    }

    private Map<String, Object> parseArgs(String argumentsJson) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> args = objectMapper.readValue(
                    argumentsJson, new TypeReference<Map<String, Object>>() { });
            return args == null ? new LinkedHashMap<>() : args;
        } catch (Exception e) {
            throw new BusinessException("工具参数不是合法 JSON 对象");
        }
    }

    private Long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    /** 参数签名：用于确认卡片去重（同一工具不同参数必须是不同动作） */
    private String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                builder.append(String.format("%02x", b));
            }
            return builder.toString();
        } catch (Exception e) {
            return Integer.toHexString(text.hashCode());
        }
    }

    private String success(Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("data", data);
        return toJson(body);
    }

    private String error(String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("message", message == null ? "工具执行失败" : message);
        return toJson(body);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "{}";
        }
    }

    private String abbreviate(String text) {
        if (text == null) {
            return null;
        }
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() <= SUMMARY_CHARS ? flat : flat.substring(0, SUMMARY_CHARS);
    }
}
