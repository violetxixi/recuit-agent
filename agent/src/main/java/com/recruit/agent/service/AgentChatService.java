package com.recruit.agent.service;

import com.recruit.agent.dto.ChatResult;
import com.recruit.conversation.dto.ConversationCreateRequest;
import com.recruit.conversation.dto.MessageAppendRequest;
import com.recruit.conversation.service.ConversationService;
import com.recruit.mailbox.tool.MailboxTools;
import dev.langchain4j.exception.TimeoutException;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.service.AiServices;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Agent 对话编排：声明式绑定工具 + 对话落库。
 * <p>
 * 工具绑定交给 LangChain4j 的 {@link AiServices}：
 * <pre>
 * AiServices.builder(MailAssistant.class).chatModel(model).tools(mailboxTools).build()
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

    private final MailboxTools mailboxTools;
    /** 对话持久化统一接口（本类不直接接触 Mapper/SQL） */
    private final ConversationService conversationService;
    /** ChatModel 实例 → AiService 代理（模型实例按需构建，用 LRU + 上限避免缓存无限增长） */
    private final Map<ChatModel, MailAssistant> assistants = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<ChatModel, MailAssistant> eldest) {
                    return size() > MAX_CACHED_ASSISTANTS;
                }
            });

    public AgentChatService(MailboxTools mailboxTools, ConversationService conversationService) {
        this.mailboxTools = mailboxTools;
        this.conversationService = conversationService;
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
        Long activeSessionId = null;
        boolean persisted = false;

        if (sessionId == null) {
            // 新会话：创建会话并写入用户消息；数据库不可用时降级，不阻断对话
            try {
                ConversationCreateRequest create = new ConversationCreateRequest();
                create.setTitle(titleFrom(prompt));
                create.setContent(prompt);
                activeSessionId = conversationService.create(create).getId();
                persisted = true;
            } catch (RuntimeException e) {
                log.warn("新建会话失败，本次对话不落库: {}", e.getMessage());
            }
        } else {
            // 指定会话：不存在/非本人属于客户端错误，直接抛出，不做降级
            MessageAppendRequest userMessage = new MessageAppendRequest();
            userMessage.setRole("USER");
            userMessage.setContent(prompt);
            conversationService.appendMessage(sessionId, userMessage);
            activeSessionId = sessionId;
            persisted = true;
        }

        String reply = runAgent(model, prompt);

        // 助手回复落库。失败只记日志：回复已经生成，不应因写库失败而丢掉
        if (persisted && reply != null && !reply.isBlank()) {
            try {
                MessageAppendRequest assistant = new MessageAppendRequest();
                assistant.setRole("ASSISTANT");
                assistant.setContent(reply);
                conversationService.appendMessage(activeSessionId, assistant);
            } catch (RuntimeException e) {
                log.warn("助手回复落库失败 sessionId={}: {}", activeSessionId, e.getMessage());
            }
        }
        return new ChatResult(activeSessionId, reply);
    }

    /** 同一 ChatModel 复用同一个 AiService 代理（构建代理有反射开销） */
    private MailAssistant assistantOf(ChatModel model) {
        return assistants.computeIfAbsent(model, m -> AiServices.builder(MailAssistant.class)
                .chatModel(m)
                .tools(mailboxTools)
                .maxSequentialToolsInvocations(MAX_TOOL_ROUNDS)
                .build());
    }

    /** 调模型：工具循环由 AiServices 内部完成，这里只处理超时/轮次超限两类可预期异常 */
    private String runAgent(ChatModel model, String prompt) {
        try {
            String reply = assistantOf(model).chat(prompt);
            return reply == null ? "" : reply;
        } catch (TimeoutException e) {
            // 本地小模型/隧道链路生成慢时很常见：给出可操作的提示，而不是 500
            log.warn("模型响应超时: {}", e.getMessage());
            return "模型响应超时：当前模型生成较慢，请稍后重试，或在「模型管理」中切换更快的模型。";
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
