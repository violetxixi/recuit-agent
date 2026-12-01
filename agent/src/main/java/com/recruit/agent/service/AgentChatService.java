package com.recruit.agent.service;

import com.recruit.agent.dto.ChatResult;
import com.recruit.agent.tool.AgentDelegationTools;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.ConversationCreateRequest;
import com.recruit.conversation.dto.MessageAppendRequest;
import com.recruit.conversation.dto.MessageVO;
import com.recruit.conversation.service.ConversationService;
import com.recruit.llm.tool.ChatAttachmentTools;
import com.recruit.llm.stream.ChatStreamSink;
import com.recruit.interview.tool.InterviewTools;
import com.recruit.memory.service.AgentMemoryService;
import com.recruit.mailbox.tool.MailboxTools;
import com.recruit.mailclassify.tool.MailClassifyTools;
import com.recruit.personaltool.support.PersonalToolProvider;
import com.recruit.resume.tool.JobMatchTools;
import com.recruit.resume.tool.ResumeImportTools;
import com.recruit.resume.tool.ResumeTools;
import com.recruit.task.tool.TaskTools;
import com.recruit.tool.support.AgentQueryContext;
import com.recruit.tool.support.AgentToolCatalog;
import com.recruit.tool.support.AgentToolCatalog.Domain;
import com.recruit.tool.support.ToolCallListener;
import com.recruit.tool.support.ToolSwitch;
import dev.langchain4j.exception.InternalServerException;
import dev.langchain4j.exception.TimeoutException;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.TokenStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Agent 对话编排：声明式绑定工具 + 对话落库。
 * <p>
 * 工具绑定交给 LangChain4j 的 {@link AiServices}，并按 {@link AgentIntentRouter} 的路由结果
 * 只下发相关业务域的工具 Bean：
 * <pre>
 * AiServices.builder(MailAssistant.class)
 *     .chatModel(model)
 *     .tools(toolBeansFor(intentRouter.route(prompt)))   // 单域 4~8 个工具，无法判定时回退全量
 *     .build()
 * </pre>
 * 框架自动完成"下发工具定义 → 解析模型返回的调用请求 → 反射执行 {@code @Tool} 方法
 * → 回填 ToolExecutionResultMessage → 再次请求模型"的整条循环，业务侧只调
 * {@link MailAssistant#chat(String)} 即可，不再手写循环与按工具名分发。
 * <p>
 * 模型实例每个用户可能不同（各自激活的模型/密钥），且构建 AiService 代理有反射开销，
 * 所以按 ChatModel 实例缓存代理：同一模型对象下的多次对话复用同一个 Assistant。
 * <p>
 * 持久化：对话内容通过 {@link ConversationService} 落库（用户消息 + 助手回复）。
 * 新建会话失败（如数据库不可用）时降级为"本次不落库"，不阻断对话；
 * 但指定 sessionId 时，越权/不存在等错误会直接抛给前端。
 * <p>
 * 记忆管理（{@link AgentMemoryService}）：
 * <ul>
 *   <li>生成前：检索短期对话/长期偏好/关键信息，拼在用户输入之前注入提示词（不影响落库内容）；</li>
 *   <li>生成后：异步捕获本轮对话，写库在独立线程池完成，失败或队列满均不影响对话返回。</li>
 * </ul>
 */
@Component
public class AgentChatService {

    private static final Logger log = LoggerFactory.getLogger(AgentChatService.class);

    /** 单次对话最多允许的连续工具调用次数（超过后框架抛异常，这里转成友好提示） */
    private static final int MAX_TOOL_ROUNDS = 5;
    /** AiService 代理缓存上限：ChatModel 按请求可能新建实例，必须有界，避免内存泄漏 */
    private static final int MAX_CACHED_ASSISTANTS = 32;
    /** 新会话标题取自首句，避免完全依赖前端传标题 */
    private static final int TITLE_LENGTH = 30;
    /** 模型返回空内容时的兜底回复：必须落库，否则刷新后该轮对话只剩用户消息 */
    private static final String EMPTY_REPLY = "模型未返回内容，请重试或切换更快的模型。";
    /** 模型生成超时的友好提示（同步/流式共用） */
    private static final String TIMEOUT_REPLY =
            "模型响应超时：当前模型生成较慢，请稍后重试，或在「模型管理」中切换更快的模型。";
    /** 上游网关超时（如 Cloudflare 524）的友好提示，同样落库，保证刷新后能看到失败原因 */
    private static final String GATEWAY_TIMEOUT_REPLY =
            "模型服务网关超时（HTTP 524）：当前模型经代理/隧道转发，生成时间超过网关限制。"
                    + "请改用直连地址（如内网 Ollama/one-api）或切换更快的模型后重试。";
    /** 未预期异常的兜底文案：不把底层异常细节（可能含密钥/地址）写进对话记录 */
    private static final String GENERIC_FAILURE_REPLY = "回复生成失败，请稍后重试或切换模型。";
    /**
     * 助手"正在生成"占位消息。
     * <p>
     * 在调用模型之前先落库，用户刷新页面/断开连接后，前端仍能从历史记录看到该轮正在生成，
     * 并据此轮询后续结果；生成完成后原地更新这条消息，避免"刷新后只剩用户提问"。
     * 前端 Chat.vue 中有一份同值常量用于识别，修改时需同步。
     */
    public static final String PENDING_REPLY = "（正在生成回复…）";

    private final MailboxTools mailboxTools;
    /** 邮件分类工具：分类结果查询、详情、人工审核、统计 */
    private final MailClassifyTools mailClassifyTools;
    /** 简历解析工具：简历列表、详情、重新解析、人工修正字段 */
    private final ResumeTools resumeTools;
    /** 邮件附件简历入库工具（P2-3） */
    private final ResumeImportTools resumeImportTools;
    /** 聊天附件读取工具：列表 + 按需分段读取上传附件文本 */
    private final ChatAttachmentTools chatAttachmentTools;
    /** 岗位/匹配只读工具（P0：A4 只读） */
    private final JobMatchTools jobMatchTools;
    /** 面试邀约只读工具（P0：A4 只读） */
    private final InterviewTools interviewTools;
    /** 异步任务状态查询工具（长任务统一"提交-查询"） */
    private final TaskTools taskTools;
    /** agent-as-tool 编排工具（P2-2）：把请求委派给各业务域子 Agent */
    private final AgentDelegationTools delegationTools;
    /** 个人工具扩展：按当前用户动态注入 HTTP/MCP/自定义函数工具 */
    private final PersonalToolProvider personalToolProvider;
    /** 轻量域路由：只给模型下发本轮相关业务域的工具，避免全量工具污染 */
    private final AgentIntentRouter intentRouter;
    /** 工具启停开关：按 Bean/域粒度过滤，停用工具不再下发给模型 */
    private final ToolSwitch toolSwitch;
    /** 委派开关：关闭时主 Agent 只绑定基础工具，退回单 Agent 模式 */
    private final boolean delegationEnabled;
    /** 对话持久化统一接口（本类不直接接触 Mapper/SQL） */
    private final ConversationService conversationService;
    /** 分层记忆服务：生成前注入、生成后异步捕获 */
    private final AgentMemoryService memoryService;
    /**
     * 代理缓存键：同一模型 + 同一工具路由 + 同一用户复用一个 AiService 代理。
     * 路由结果不同（例如本轮只绑邮件域、下轮只绑简历域）时必须使用不同代理，
     * 否则模型会看到上一次绑定的工具集合。
     * <p>
     * 必须包含 userId：个人工具按用户隔离，而共享模型的 ChatModel 实例可能被多个用户复用，
     * 若代理跨用户共享，A 用户可能看到 B 用户的个人工具定义。
     */
    private record AssistantKey(ChatModel model, String routeKey, Long userId) { }

    /**
     * 流式代理缓存键。
     * <p>
     * 比同步多一个 userId：流式代理内部持有带登录身份的模型包装器
     * （{@link ContextualStreamingChatModel}），不同用户的身份绝不能互相复用。
     */
    private record StreamingAssistantKey(StreamingChatModel model, String routeKey, Long userId) { }

    /** ChatModel + 路由 → AiService 代理（模型实例按需构建，用 LRU + 上限避免缓存无限增长） */
    private final Map<AssistantKey, MailAssistant> assistants = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<AssistantKey, MailAssistant> eldest) {
                    return size() > MAX_CACHED_ASSISTANTS;
                }
            });
    /** 流式 ChatModel + 路由 → 流式 AiService 代理，缓存策略与同步一致 */
    private final Map<StreamingAssistantKey, StreamingMailAssistant> streamingAssistants =
            Collections.synchronizedMap(
                    new LinkedHashMap<>(16, 0.75f, true) {
                        @Override
                        protected boolean removeEldestEntry(Map.Entry<StreamingAssistantKey, StreamingMailAssistant> eldest) {
                            return size() > MAX_CACHED_ASSISTANTS;
                        }
                    });

    public AgentChatService(MailboxTools mailboxTools,
                            MailClassifyTools mailClassifyTools,
                            ResumeTools resumeTools,
                            ResumeImportTools resumeImportTools,
                            ChatAttachmentTools chatAttachmentTools,
                            JobMatchTools jobMatchTools,
                            InterviewTools interviewTools,
                            TaskTools taskTools,
                            AgentDelegationTools delegationTools,
                            PersonalToolProvider personalToolProvider,
                            ConversationService conversationService,
                            AgentMemoryService memoryService,
                            AgentIntentRouter intentRouter,
                            ToolSwitch toolSwitch,
                            @Value("${agent.subagent.delegation-enabled:false}") boolean delegationEnabled) {
        this.mailboxTools = mailboxTools;
        this.mailClassifyTools = mailClassifyTools;
        this.resumeTools = resumeTools;
        this.resumeImportTools = resumeImportTools;
        this.chatAttachmentTools = chatAttachmentTools;
        this.jobMatchTools = jobMatchTools;
        this.interviewTools = interviewTools;
        this.taskTools = taskTools;
        this.delegationTools = delegationTools;
        this.personalToolProvider = personalToolProvider;
        this.conversationService = conversationService;
        this.memoryService = memoryService;
        this.intentRouter = intentRouter;
        this.toolSwitch = toolSwitch;
        this.delegationEnabled = delegationEnabled;
    }

    /**
     * 带工具调用 + 持久化的对话入口。
     *
     * @param model     当前用户激活并构建好的 ChatModel
     * @param prompt    用户输入
     * @param sessionId 目标会话 id；为空则自动新建会话
     * @return 会话 id（未落库时为 null）+ 模型最终回复
     */
    public ChatResult chat(ChatModel model, String prompt, Long sessionId) {
        return chat(model, prompt, prompt, sessionId);
    }

    /**
     * 带附件上下文的同步对话。
     * <p>
     * 两个提示词分离：
     * <ul>
     *   <li>displayPrompt：用户可见/落库内容（含「[附件：xxx]」标记），用于会话标题、历史记录、轨迹与记忆；</li>
     *   <li>effectivePrompt：实际发给模型的内容（附件正文 + 用户问题），不落库，避免历史记录被长文本污染。</li>
     * </ul>
     */
    public ChatResult chat(ChatModel model, String displayPrompt, String effectivePrompt, Long sessionId) {
        Prepared prepared = prepare(displayPrompt, sessionId);
        Long activeSessionId = prepared.sessionId();
        Long placeholderId = prepared.placeholderId();
        boolean persisted = prepared.persisted();

        // 生成前注入记忆上下文（落库的仍是用户原始输入，不包含记忆片段）
        String promptWithMemory = withMemory(effectivePrompt, activeSessionId);
        String reply;
        Long userId = CurrentUserHolder.getUserId();
        // 记录本轮用户输入 + 会话 id：工具执行器据此把"用户问题 + 实际调用工具"写入评测/轨迹日志
        AgentQueryContext.set(userId, activeSessionId, displayPrompt, null);
        try {
            reply = runAgent(model, promptWithMemory, effectivePrompt, userId);
        } catch (RuntimeException e) {
            // 未预期异常也要落一条助手消息：否则刷新后该轮只剩用户消息，看起来像"后端没回复"
            if (persisted) {
                replaceOrAppend(activeSessionId, placeholderId, GENERIC_FAILURE_REPLY);
            }
            throw e;
        } finally {
            AgentQueryContext.clear(userId);
        }

        // 空回复同样落库兜底，避免前端/历史记录出现"只有提问没有回答"的断档
        if (reply == null || reply.isBlank()) {
            reply = EMPTY_REPLY;
        }
        if (persisted) {
            replaceOrAppend(activeSessionId, placeholderId, reply);
        }
        // 本轮交互完成：异步捕获记忆（失败不影响对话）
        captureMemory(activeSessionId, displayPrompt, reply);
        return new ChatResult(activeSessionId, reply);
    }

    /**
     * 流式对话：逐 token 回调 {@code sink}，同时保持与同步版本一致的落库语义。
     * <p>
     * 关键点：
     * <ul>
     *   <li>模型回调线程与执行线程不同，落库统一放在 future 完成后的执行线程（SecurityContext 内）；</li>
     *   <li>客户端断开（sink.cancelled()）后停止累积文本，模型结束后把已生成部分落库并标注"已停止生成"；</li>
     *   <li>失败时把错误文案落库并推给前端，避免刷新后只剩用户消息。</li>
     * </ul>
     */
    public ChatResult chatStream(StreamingChatModel model, String prompt, Long sessionId, ChatStreamSink sink) {
        return chatStream(model, prompt, prompt, sessionId, sink);
    }

    /**
     * 带附件上下文的流式对话：displayPrompt 落库展示（含附件名），effectivePrompt 发给模型（含附件正文）。
     */
    public ChatResult chatStream(StreamingChatModel model, String displayPrompt, String effectivePrompt,
                                 Long sessionId, ChatStreamSink sink) {
        Prepared prepared = prepare(displayPrompt, sessionId);
        Long activeSessionId = prepared.sessionId();
        Long placeholderId = prepared.placeholderId();
        boolean persisted = prepared.persisted();

        // 先告诉前端会话 id：新会话时前端据此后续沿用
        sink.meta(activeSessionId);

        // 生成前注入记忆上下文（与同步链路一致，落库内容仍是原始输入）
        String promptWithMemory = withMemory(effectivePrompt, activeSessionId);

        // 用线程安全的 StringBuffer：模型回调线程持续 append，超时兜底路径下执行线程可能并发读取
        StringBuffer full = new StringBuffer();
        CompletableFuture<StreamOutcome> future = new CompletableFuture<>();
        StreamOutcome outcome;
        Long userId = CurrentUserHolder.getUserId();
        if (userId == null) {
            // SSE 工作线程应由 Controller 复制 SecurityContext，这里为 null 说明链路有缺陷：
            // 记录埋点便于定位"工具提示未登录"一类问题，同时不阻断对话（工具会自行返回可读错误）
            log.warn("流式对话缺少登录用户上下文，工具将按未登录身份执行，sessionId={}", activeSessionId);
        }
        // 流式链路同样记录本轮输入 + 会话 id，并把工具事件实时推给 SSE
        AgentQueryContext.set(userId, activeSessionId, displayPrompt, new ToolCallListener() {
            @Override
            public void onToolStart(String toolCode) {
                sink.toolStart(toolCode);
            }

            @Override
            public void onToolEnd(String toolCode, boolean success, long elapsedMs) {
                sink.toolEnd(toolCode, success, elapsedMs);
            }

            @Override
            public void onConfirmRequired(String pendingActionId, String toolCode, String title,
                                          String target, String message) {
                sink.confirmRequired(pendingActionId, toolCode, title, target, message);
            }
        });
        try {
            try {
                TokenStream stream = streamingAssistantOf(model, effectivePrompt, userId).chat(promptWithMemory);
                stream.onPartialResponse(text -> {
                            if (text == null || text.isEmpty() || sink.cancelled()) {
                                return;
                            }
                            full.append(text);
                            sink.token(text);
                        })
                        .onCompleteResponse(response -> {
                            String text = full.toString();
                            // 兜底：个别 OpenAI 兼容服务不真正逐片返回（没有触发过 partial），
                            // 此时用完整响应补齐，并一次性推给前端，避免对话内容为空
                            if (text.isEmpty() && response != null && response.aiMessage() != null
                                    && response.aiMessage().text() != null) {
                                text = response.aiMessage().text();
                                full.append(text);
                                if (!sink.cancelled()) {
                                    sink.token(text);
                                }
                            }
                            future.complete(new StreamOutcome(text, null));
                        })
                        .onError(error -> future.complete(new StreamOutcome(full.toString(), error)))
                        .start();
            } catch (RuntimeException e) {
                future.complete(new StreamOutcome(full.toString(), e));
            }

            try {
                // 兜底上限：正常由模型超时/前端取消结束；这里防止异常情况下线程永久挂起
                outcome = future.get(15, TimeUnit.MINUTES);
            } catch (java.util.concurrent.TimeoutException e) {
                outcome = new StreamOutcome(full.toString(), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                outcome = new StreamOutcome(full.toString(), e);
            } catch (Exception e) {
                outcome = new StreamOutcome(full.toString(), e);
            }
        } finally {
            AgentQueryContext.clear(userId);
        }

        String partial = full.toString();

        // 客户端已断开：保存已生成部分，刷新后不会看到空会话
        if (sink.cancelled()) {
            String stopped = partial.isBlank() ? "（已停止生成）" : partial + "\n\n（已停止生成）";
            if (persisted) {
                replaceOrAppend(activeSessionId, placeholderId, stopped);
            }
            // 用户主动停止也视为完成一轮交互：捕获已生成的部分内容
            captureMemory(activeSessionId, displayPrompt, partial);
            return new ChatResult(activeSessionId, stopped);
        }

        if (outcome.error() != null) {
            String friendly = friendlyStreamError(outcome.error());
            String content = partial.isBlank() ? friendly : partial + "\n\n" + friendly;
            if (persisted) {
                replaceOrAppend(activeSessionId, placeholderId, content);
            }
            sink.error(friendly);
            return new ChatResult(activeSessionId, content);
        }

        String reply = outcome.reply();
        if (reply == null || reply.isBlank()) {
            reply = EMPTY_REPLY;
        }
        if (persisted) {
            replaceOrAppend(activeSessionId, placeholderId, reply);
        }
        // 本轮交互完成：异步捕获记忆（失败/队列满均不影响对话返回）
        captureMemory(activeSessionId, displayPrompt, reply);
        sink.done(activeSessionId, reply);
        return new ChatResult(activeSessionId, reply);
    }

    /** 会话准备结果：会话 id、占位消息 id、是否成功落库 */
    private record Prepared(Long sessionId, Long placeholderId, boolean persisted) { }

    /** 流式结果：正常完成携带完整文本，异常携带 error */
    private record StreamOutcome(String reply, Throwable error) { }

    /**
     * 生成前注入记忆：检索当前会话的短期对话、与输入相关的长期偏好与关键信息。
     * <p>
     * 记忆片段只拼在本次请求的提示词里，不写入对话消息（落库仍是用户原始输入），
     * 因此历史记录与记忆管理页看到的内容不会被污染。
     */
    private String withMemory(String prompt, Long sessionId) {
        try {
            String context = memoryService.buildContext(CurrentUserHolder.getUserId(), sessionId, prompt);
            if (context == null || context.isBlank()) {
                return prompt;
            }
            return context + "\n\n本轮用户输入：\n" + prompt;
        } catch (RuntimeException e) {
            // 记忆检索异常时按"无记忆"继续，保证对话可用性优先
            log.warn("记忆检索失败，按无记忆继续对话: {}", e.getMessage());
            return prompt;
        }
    }

    /** 本轮交互结束后异步捕获记忆：线程池写库，失败/队列满都只记日志，不影响对话结果 */
    private void captureMemory(Long sessionId, String prompt, String reply) {
        try {
            memoryService.captureAsync(CurrentUserHolder.getUserId(), sessionId, prompt, reply);
        } catch (RuntimeException e) {
            log.warn("记忆捕获提交失败 sessionId={}: {}", sessionId, e.getMessage());
        }
    }

    /** 统一准备会话：新建或追加用户消息，并写入"正在生成"占位消息 */
    private Prepared prepare(String prompt, Long sessionId) {
        Long activeSessionId;
        boolean persisted;
        if (sessionId == null) {
            // 新会话：创建会话并写入用户消息；数据库不可用时降级，不阻断对话
            activeSessionId = createSessionSafely(prompt);
            persisted = activeSessionId != null;
        } else {
            // 指定会话：本人会话但已被删除（历史清理/并发删除）时自动降级为新会话，
            // 避免前端一直持有失效 sessionId 导致后续消息全部发送失败；越权等错误仍直接抛出
            MessageAppendRequest userMessage = new MessageAppendRequest();
            userMessage.setRole("USER");
            userMessage.setContent(prompt);
            try {
                conversationService.appendMessage(sessionId, userMessage);
                activeSessionId = sessionId;
                persisted = true;
            } catch (BusinessException e) {
                String message = e.getMessage() == null ? "" : e.getMessage();
                if (!message.startsWith("会话不存在")) {
                    throw e;
                }
                log.warn("会话 {} 已不存在，自动新建会话继续对话", sessionId);
                activeSessionId = createSessionSafely(prompt);
                persisted = activeSessionId != null;
            }
        }
        // 先落一条"正在生成"占位消息：刷新/断线后历史记录不会缺这一轮助手消息
        Long placeholderId = persisted ? appendPending(activeSessionId) : null;
        return new Prepared(activeSessionId, placeholderId, persisted);
    }

    /** 新建会话；失败时降级为本次不落库，返回 null，不阻断对话 */
    private Long createSessionSafely(String prompt) {
        try {
            ConversationCreateRequest create = new ConversationCreateRequest();
            create.setTitle(titleFrom(prompt));
            create.setContent(prompt);
            return conversationService.create(create).getId();
        } catch (RuntimeException e) {
            log.warn("新建会话失败，本次对话不落库: {}", e.getMessage());
            return null;
        }
    }

    /** 流式异常 → 可展示文案（不泄露底层地址/密钥等细节） */
    private String friendlyStreamError(Throwable error) {
        // 模型自身超时（langchain4j TimeoutException）与 future.get 的 JDK 超时都归为"生成超时"
        if (error instanceof TimeoutException || error instanceof java.util.concurrent.TimeoutException) {
            return TIMEOUT_REPLY;
        }
        if (error instanceof InternalServerException) {
            return GATEWAY_TIMEOUT_REPLY;
        }
        return GENERIC_FAILURE_REPLY;
    }

    /** 占位消息存在则原地替换，否则退化为追加（占位落库失败时仍保证有助手消息） */
    private void replaceOrAppend(Long sessionId, Long placeholderId, String content) {
        if (placeholderId != null) {
            try {
                conversationService.updateAssistantMessage(sessionId, placeholderId, content);
                return;
            } catch (RuntimeException e) {
                log.warn("更新助手占位消息失败 sessionId={}, messageId={}: {}",
                        sessionId, placeholderId, e.getMessage());
            }
        }
        persistAssistant(sessionId, content);
    }

    /** 写入助手占位消息并返回其 id；失败返回 null，由调用方退化为"生成后追加" */
    private Long appendPending(Long sessionId) {
        try {
            MessageAppendRequest pending = new MessageAppendRequest();
            pending.setRole("ASSISTANT");
            pending.setContent(PENDING_REPLY);
            MessageVO vo = conversationService.appendMessage(sessionId, pending);
            return vo == null ? null : vo.getId();
        } catch (RuntimeException e) {
            log.warn("助手占位消息落库失败 sessionId={}: {}", sessionId, e.getMessage());
            return null;
        }
    }

    /** 助手消息落库；失败只记日志：回复已经生成，不应因写库失败而丢掉 */
    private void persistAssistant(Long sessionId, String content) {
        if (sessionId == null || content == null || content.isBlank()) {
            return;
        }
        try {
            MessageAppendRequest assistant = new MessageAppendRequest();
            assistant.setRole("ASSISTANT");
            assistant.setContent(content);
            conversationService.appendMessage(sessionId, assistant);
        } catch (RuntimeException e) {
            log.warn("助手回复落库失败 sessionId={}: {}", sessionId, e.getMessage());
        }
    }

    /** 同一 ChatModel + 同一工具路由 + 同一用户复用同一个 AiService 代理（构建代理有反射开销） */
    private MailAssistant assistantOf(ChatModel model, String prompt, Long userId) {
        Set<Domain> domains = intentRouter.route(prompt);
        String routeKey = routeKey(domains);
        return assistants.computeIfAbsent(new AssistantKey(model, routeKey, userId), key ->
                AiServices.builder(MailAssistant.class)
                        .chatModel(key.model())
                        .tools(toolBeansFor(domains))
                        .toolProvider(personalToolProvider)
                        .maxSequentialToolsInvocations(MAX_TOOL_ROUNDS)
                        .build());
    }

    /**
     * 流式 AiService 代理：工具调用同样由 AiServices 在流式模式下自动执行。
     * <p>
     * 必须用 {@link ContextualStreamingChatModel} 包一层：流式模式下工具不是在本线程执行，
     * 而是在模型客户端的回调线程执行，若不带登录身份，工具内部的 {@code CurrentUserHolder}
     * 会取到 null（表现为"已绑定邮箱却提示未登录"）。
     * 缓存键包含 userId，避免不同用户的身份快照互相复用。
     */
    private StreamingMailAssistant streamingAssistantOf(StreamingChatModel model, String prompt, Long userId) {
        Set<Domain> domains = intentRouter.route(prompt);
        String routeKey = routeKey(domains);
        if (userId == null) {
            // 未登录不缓存：避免把"空身份"的包装器缓存在某个缓存键上，后续正常请求复用到坏实例
            return AiServices.builder(StreamingMailAssistant.class)
                    .streamingChatModel(ContextualStreamingChatModel.wrap(model))
                    .tools(toolBeansFor(domains))
                    .toolProvider(personalToolProvider)
                    .maxSequentialToolsInvocations(MAX_TOOL_ROUNDS)
                    .build();
        }
        return streamingAssistants.computeIfAbsent(new StreamingAssistantKey(model, routeKey, userId), key ->
                AiServices.builder(StreamingMailAssistant.class)
                        .streamingChatModel(ContextualStreamingChatModel.wrap(key.model()))
                        .tools(toolBeansFor(domains))
                        .toolProvider(personalToolProvider)
                        .maxSequentialToolsInvocations(MAX_TOOL_ROUNDS)
                        .build());
    }

    /**
     * 路由结果 + 工具启停快照 → 缓存键。
     * <p>
     * 必须把启停状态纳入键：否则某个域从"全部停用"变为"启用"后，
     * 复用的旧代理里仍然没有该域的工具。25 次 isEnabled 命中本地缓存，开销可忽略。
     */
    private String routeKey(Set<Domain> domains) {
        String route = domains == null || domains.isEmpty()
                ? "ALL"
                : String.join("+", domains.stream().map(Enum::name).sorted().toList());
        StringBuilder enabled = new StringBuilder(AgentToolCatalog.codes().size());
        for (String code : AgentToolCatalog.codes()) {
            enabled.append(toolSwitch.isEnabled(code) ? '1' : '0');
        }
        return route + "#" + enabled;
    }

    /**
     * 按域组装本轮工具 Bean。
     * <p>
     * 规则：
     * <ul>
     *   <li>路由命中单个域：只绑定该域工具 + 通用任务工具（getTaskStatus）；</li>
     *   <li>路由为空（寒暄/无法判定/跨域）：绑定全部工具，保证可用性；</li>
     *   <li>某个域下所有工具都被停用：整 Bean 不下发，模型根本看不到；</li>
     *   <li>单个工具停用：Bean 仍下发，由 {@code AgentToolExecutor} 在执行期拦截并返回可读错误。</li>
     * </ul>
     * 委派工具只在"全量模式"且开关打开时绑定：单域问题直接调域内工具，没必要再委派一层。
     */
    private Object[] toolBeansFor(Set<Domain> domains) {
        boolean all = domains == null || domains.isEmpty();
        List<Object> beans = new ArrayList<>();
        if (all || domains.contains(Domain.MAIL)) {
            addIfEnabled(beans, Domain.MAIL, mailboxTools);
        }
        if (all || domains.contains(Domain.CLASSIFY)) {
            addIfEnabled(beans, Domain.CLASSIFY, mailClassifyTools);
        }
        if (all || domains.contains(Domain.RESUME)) {
            addIfEnabled(beans, Domain.RESUME, resumeTools);
            addIfEnabled(beans, Domain.RESUME, resumeImportTools);
            // 附件读取与简历同域：用户提到"附件/文档"时通常就在简历域，需要能按需读取正文
            addIfEnabled(beans, Domain.RESUME, chatAttachmentTools);
        }
        if (all || domains.contains(Domain.RECRUIT_FLOW)) {
            addIfEnabled(beans, Domain.RECRUIT_FLOW, jobMatchTools);
            addIfEnabled(beans, Domain.RECRUIT_FLOW, interviewTools);
        }
        // 任务状态是横切能力：任何域都可能需要查询异步任务进度
        addIfEnabled(beans, Domain.TASK, taskTools);
        // 委派只作为"跨域/无法判定"时的兜底路径，单域问题不走委派
        if (delegationEnabled && all) {
            addIfEnabled(beans, Domain.DELEGATION, delegationTools);
        }
        return beans.toArray();
    }

    /** 域下至少有一个工具启用时才绑定对应 Bean，避免整域停用后仍出现在工具列表 */
    private void addIfEnabled(List<Object> beans, Domain domain, Object bean) {
        for (String code : AgentToolCatalog.codesOf(domain)) {
            if (toolSwitch.isEnabled(code)) {
                beans.add(bean);
                return;
            }
        }
    }

    /** 调模型：工具循环由 AiServices 内部完成，这里只处理超时/轮次超限两类可预期异常 */
    private String runAgent(ChatModel model, String effectivePrompt, String routingPrompt, Long userId) {
        try {
            String reply = assistantOf(model, routingPrompt, userId).chat(effectivePrompt);
            return reply == null || reply.isBlank() ? EMPTY_REPLY : reply;
        } catch (TimeoutException e) {
            // 本地小模型/隧道链路生成慢时很常见：给出可操作的提示，而不是 500
            log.warn("模型响应超时: {}", e.getMessage());
            return TIMEOUT_REPLY;
        } catch (InternalServerException e) {
            // Cloudflare 隧道对长时间生成会返回 524；统一转成可落库的友好提示
            log.warn("模型服务网关/上游异常: {}", e.getMessage());
            return GATEWAY_TIMEOUT_REPLY;
        } catch (RuntimeException e) {
            String message = e.getMessage() == null ? "" : e.getMessage().toLowerCase();
            if (message.contains("sequential tool")) {
                log.warn("Agent 工具调用达到上限 {} 次", MAX_TOOL_ROUNDS);
                return "工具调用次数超过上限，请把问题拆得更具体一些再试。";
            }
            throw e;
        }
    }

    /** 用首句生成会话标题：压缩空白并截断，空输入交给 ConversationService 兜底 */
    private String titleFrom(String prompt) {
        String flat = prompt == null ? "" : prompt.replaceAll("\\s+", " ").trim();
        if (flat.isEmpty()) {
            return "新会话";
        }
        return flat.length() <= TITLE_LENGTH ? flat : flat.substring(0, TITLE_LENGTH);
    }
}
