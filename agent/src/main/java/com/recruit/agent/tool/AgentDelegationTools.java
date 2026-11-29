package com.recruit.agent.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.agent.subagent.SubAgentFactory;
import com.recruit.agent.subagent.SubAgentType;
import com.recruit.common.BusinessException;
import com.recruit.eval.service.ToolCallLogService;
import com.recruit.tool.support.AgentQueryContext;
import com.recruit.tool.support.ToolSwitch;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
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
 * agent-as-tool 编排工具：把主 Agent 的请求委派给各业务域子 Agent。
 * <p>
 * 与普通工具的区别：
 * <ul>
 *   <li>执行体是一次<b>完整的子 Agent 对话</b>（内部还会调用域内工具），耗时从数秒到数十秒；</li>
 *   <li>因此<b>不使用</b> {@code AgentToolExecutor} 的线程池——否则 4 个工具线程既跑委派又跑子 Agent 工具，
 *       并发高时会把线程池占满形成自锁。这里使用独立的委派线程池，并将时间上限控制在配置值内；</li>
 *   <li>身份透传：委派线程必须复制请求线程的 SecurityContext，否则子 Agent 的工具会取不到当前用户；</li>
 *   <li>失败不抛出：统一返回 JSON，让主 Agent 可以降级为"单 Agent 直接回答"；</li>
 *   <li>评测：委派结果同样写入 tool_call_log，便于统计"选错委派目标"的样本。</li>
 * </ul>
 * 返回值协议与其它工具一致：{@code {"success":true,"data":{...}}} / {@code {"success":false,"message":"..."}}。
 */
@Component
public class AgentDelegationTools {

    private static final Logger log = LoggerFactory.getLogger(AgentDelegationTools.class);

    /** 委派线程数：同时进行的子 Agent 对话上限，避免过多模型并发 */
    private static final int POOL_SIZE = 4;
    /** 等待队列：满了直接返回"繁忙"，不阻塞主对话 */
    private static final int QUEUE_CAPACITY = 16;

    private final SubAgentFactory subAgentFactory;
    private final ObjectMapper objectMapper;
    private final ToolCallLogService toolCallLogService;
    /** 工具启停开关：委派工具同样受 agent_tool.enabled 管控，避免绕过统一治理 */
    private final ToolSwitch toolSwitch;
    /** 子 Agent 单次执行上限（秒），默认 120s，覆盖多轮工具调用 + 模型生成 */
    private final int timeoutSeconds;

    private final ExecutorService executor;

    public AgentDelegationTools(SubAgentFactory subAgentFactory,
                                ObjectMapper objectMapper,
                                ToolCallLogService toolCallLogService,
                                ToolSwitch toolSwitch,
                                @Value("${agent.subagent.timeout-seconds:120}") int timeoutSeconds) {
        this.subAgentFactory = subAgentFactory;
        this.objectMapper = objectMapper;
        this.toolCallLogService = toolCallLogService;
        this.toolSwitch = toolSwitch;
        this.timeoutSeconds = Math.max(10, timeoutSeconds);
        this.executor = new ThreadPoolExecutor(
                POOL_SIZE, POOL_SIZE, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(QUEUE_CAPACITY),
                runnable -> {
                    Thread thread = new Thread(runnable, "agent-delegate");
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    // ==================== 委派工具 ====================

    /**
     * 委派邮件实时收件箱相关问题。
     * <p>
     * 使用示例：「帮我看看最新 10 封邮件」→ 主 Agent 可委派给邮件助手。
     */
    @Tool(name = "askMailAgent", value = "把「实时收件箱读取/检索」类任务委派给邮件助手子 Agent（绑定实时 IMAP 只读工具）。"
            + "适用于：查看/搜索收件箱邮件、查看邮件详情、标记已读未读。"
            + "question 需要写清楚完整诉求与必要上下文；返回子 Agent 的最终答复。")
    public String askMailAgent(@P("委派给邮件助手的完整问题，包含必要上下文（如关键词、日期范围、邮件序号）") String question) {
        return delegate("askMailAgent", SubAgentType.MAIL, question);
    }

    /**
     * 委派邮件分类相关问题。
     */
    @Tool(name = "askClassifyAgent", value = "把「已同步邮件与简历分类」类任务委派给邮件分类助手子 Agent。"
            + "适用于：某邮箱已同步邮件列表、分类结果与判定依据、人工审核、分类统计。"
            + "question 需要写清楚完整诉求（含 mailboxId / mailId / 分类记录 id 时请一并给出）。")
    public String askClassifyAgent(@P("委派给邮件分类助手的完整问题，包含必要的 id 与筛选条件") String question) {
        return delegate("askClassifyAgent", SubAgentType.CLASSIFY, question);
    }

    /**
     * 委派简历相关问题。
     */
    @Tool(name = "askResumeAgent", value = "把「简历数据与解析任务」类任务委派给简历助手子 Agent。"
            + "适用于：简历列表/详情、提交重新解析、修正字段、把邮件附件简历入库、查询异步任务进度。"
            + "question 需要写清楚完整诉求（含 resumeId / mailId / taskId 时请一并给出）。")
    public String askResumeAgent(@P("委派给简历助手的完整问题，包含必要的 id 与目标字段") String question) {
        return delegate("askResumeAgent", SubAgentType.RESUME, question);
    }

    /**
     * 委派招聘流程查询（只读）。
     */
    @Tool(name = "askRecruitFlowAgent", value = "把「岗位 / 匹配 / 面试邀约」查询类任务委派给招聘流程助手子 Agent（只读）。"
            + "适用于：岗位 JD 列表、简历-岗位匹配结果、面试邀约列表。"
            + "不要用它发起匹配或发送邀约——这些写操作尚未开放。")
    public String askRecruitFlowAgent(@P("委派给招聘流程助手的完整问题，包含岗位/状态等筛选条件") String question) {
        return delegate("askRecruitFlowAgent", SubAgentType.RECRUIT_FLOW, question);
    }

    // ==================== 内部实现 ====================

    /** 委派执行：启停校验 + 独立线程池 + 超时 + 身份透传 + 统一 JSON 返回 + 评测日志 */
    private String delegate(String toolName, SubAgentType type, String question) {
        long start = System.currentTimeMillis();
        // P1：委派工具同样受 agent_tool.enabled 管控，停用后不执行任何子 Agent 逻辑
        if (!toolSwitch.isEnabled(toolName)) {
            long elapsed = System.currentTimeMillis() - start;
            recordLog(toolName, false, elapsed);
            log.warn("委派工具已停用 tool={}", toolName);
            return toJson(false, null, "工具已停用：" + toolName + "，请联系管理员在「工具管理」中启用后再试");
        }
        DelegateOutcome outcome = doDelegate(type, question);
        long elapsed = System.currentTimeMillis() - start;
        recordLog(toolName, outcome.success(), elapsed);
        return toJson(outcome.success(), outcome.data(), outcome.message());
    }

    /** 评测日志：与普通工具使用同一张表与同一口径；提交失败不影响委派结果 */
    private void recordLog(String toolName, boolean success, long elapsed) {
        try {
            toolCallLogService.recordAsync(toolName, AgentQueryContext.get(), success, elapsed);
        } catch (RuntimeException e) {
            log.debug("委派日志提交失败 tool={}: {}", toolName, e.getMessage());
        }
    }

    /** 实际委派主体：所有返回都转成 DelegateOutcome，保证外层统一记录日志 */
    private DelegateOutcome doDelegate(SubAgentType type, String question) {
        if (!subAgentFactory.isEnabled()) {
            return DelegateOutcome.fail("多 Agent 委派当前未启用，请直接说明可查询的内容或联系管理员");
        }
        if (question == null || question.isBlank()) {
            return DelegateOutcome.fail("委派内容不能为空，请补充具体问题");
        }
        SecurityContext context = SecurityContextHolder.getContext();
        Future<String> future;
        try {
            future = executor.submit(() -> {
                SecurityContextHolder.setContext(context);
                try {
                    return subAgentFactory.ask(type, question);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });
        } catch (RejectedExecutionException e) {
            log.warn("子 Agent 委派队列已满 type={}", type.getCode());
            return DelegateOutcome.fail("子 Agent 当前繁忙，请稍后重试");
        }

        try {
            String reply = future.get(timeoutSeconds, TimeUnit.SECONDS);
            log.info("子 Agent 委派完成 type={}", type.getCode());
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("agent", type.getCode());
            data.put("agentLabel", type.getLabel());
            data.put("reply", reply);
            return DelegateOutcome.ok(data);
        } catch (TimeoutException e) {
            future.cancel(true);
            log.warn("子 Agent 委派超时 type={}, timeout={}s", type.getCode(), timeoutSeconds);
            return DelegateOutcome.fail("子 Agent 执行超时（" + timeoutSeconds + " 秒），请缩小问题范围或稍后重试");
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            return DelegateOutcome.fail("子 Agent 调用被中断，请稍后重试");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            if (cause instanceof BusinessException businessException) {
                log.warn("子 Agent 委派业务失败 type={}, message={}", type.getCode(), businessException.getMessage());
                return DelegateOutcome.fail(businessException.getMessage());
            }
            log.error("子 Agent 委派异常 type={}", type.getCode(), cause);
            return DelegateOutcome.fail("子 Agent 执行失败，请稍后重试");
        }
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
            log.error("委派工具结果序列化失败", e);
            return "{\"success\":false,\"message\":\"结果序列化失败\"}";
        }
    }

    /** 委派结果：success 决定 JSON 形态，data/message 二选一 */
    private record DelegateOutcome(boolean success, Object data, String message) {

        static DelegateOutcome ok(Object data) {
            return new DelegateOutcome(true, data, null);
        }

        static DelegateOutcome fail(String message) {
            return new DelegateOutcome(false, null, message);
        }
    }
}
