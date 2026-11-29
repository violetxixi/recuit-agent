package com.recruit.agent.subagent;

import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.interview.tool.InterviewTools;
import com.recruit.llm.entity.LlmModelConfig;
import com.recruit.llm.service.ChatModelFactory;
import com.recruit.llm.service.LlmModelService;
import com.recruit.mailbox.tool.MailboxTools;
import com.recruit.mailclassify.tool.MailClassifyTools;
import com.recruit.resume.tool.JobMatchTools;
import com.recruit.resume.tool.ResumeImportTools;
import com.recruit.resume.tool.ResumeTools;
import com.recruit.task.tool.TaskTools;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.service.AiServices;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 业务子 Agent 工厂：按「当前用户激活的模型」构建并缓存各域 AiServices 代理。
 * <p>
 * 设计要点：
 * <ul>
 *   <li><b>接口隔离</b>：每个子 Agent 是独立接口（{@link MailAgent} 等），只绑定本域工具，
 *       与主对话编排（{@code MailAssistant}）解耦，便于单独测试与演进；</li>
 *   <li><b>模型解析</b>：与主对话同源——按当前登录用户解析激活模型，再交给
 *       {@link ChatModelFactory} 构建（工厂内部按配置指纹缓存实例）；</li>
 *   <li><b>代理缓存</b>：AiServices 代理构建有反射开销，按「模型实例 + 子 Agent 类型」缓存，
 *       上限 64，避免多用户多模型场景内存无限增长；</li>
 *   <li><b>开关</b>：{@code agent.subagent.enabled=false} 时直接拒绝，便于快速回退到"单 Agent"模式。</li>
 * </ul>
 * 注意：子 Agent 内部工具调用仍然经过 {@code AgentToolExecutor}，
 * 因此 {@code agent_tool.enabled} 的启停对子 Agent 同样生效，不存在旁路。
 */
@Component
public class SubAgentFactory {

    /** AiServices 代理缓存上限：模型实例 × 4 种类型，64 足够覆盖常规多用户场景 */
    private static final int MAX_CACHED_ASSISTANTS = 64;
    /** 子 Agent 单轮最多连续工具调用次数：比主 Agent 更保守，避免子任务无限循环 */
    private static final int MAX_SUB_AGENT_TOOL_ROUNDS = 3;

    private final LlmModelService llmModelService;
    private final ChatModelFactory chatModelFactory;
    private final MailboxTools mailboxTools;
    private final MailClassifyTools mailClassifyTools;
    private final ResumeTools resumeTools;
    private final ResumeImportTools resumeImportTools;
    private final JobMatchTools jobMatchTools;
    private final InterviewTools interviewTools;
    private final TaskTools taskTools;
    /** 多 Agent 总开关：关闭后委派工具直接返回可读错误，主 Agent 走单 Agent 路径 */
    private final boolean enabled;

    /** key = 模型实例 + 子 Agent 类型；accessOrder=true 实现 LRU */
    private final Map<SubAgentKey, Object> assistants = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<SubAgentKey, Object> eldest) {
                    return size() > MAX_CACHED_ASSISTANTS;
                }
            });

    public SubAgentFactory(@Lazy LlmModelService llmModelService,
                           ChatModelFactory chatModelFactory,
                           MailboxTools mailboxTools,
                           MailClassifyTools mailClassifyTools,
                           ResumeTools resumeTools,
                           ResumeImportTools resumeImportTools,
                           JobMatchTools jobMatchTools,
                           InterviewTools interviewTools,
                           TaskTools taskTools,
                           @Value("${agent.subagent.enabled:true}") boolean enabled) {
        this.llmModelService = llmModelService;
        this.chatModelFactory = chatModelFactory;
        this.mailboxTools = mailboxTools;
        this.mailClassifyTools = mailClassifyTools;
        this.resumeTools = resumeTools;
        this.resumeImportTools = resumeImportTools;
        this.jobMatchTools = jobMatchTools;
        this.interviewTools = interviewTools;
        this.taskTools = taskTools;
        this.enabled = enabled;
    }

    /** 多 Agent 是否启用（委派工具据此快速失败） */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * 委派一次任务给指定子 Agent。
     * <p>
     * 同步执行：调用方（{@code AgentDelegationTools}）负责超时与线程隔离，
     * 这里只做"解析模型 → 取/建代理 → 执行"三件事。
     *
     * @param type   子 Agent 类型
     * @param prompt 委派给子 Agent 的完整任务描述
     * @return 子 Agent 的最终文本回复
     */
    public String ask(SubAgentType type, String prompt) {
        if (!enabled) {
            throw new BusinessException("多 Agent 委派未启用（agent.subagent.enabled=false）");
        }
        if (type == null) {
            throw new BusinessException("子 Agent 类型不能为空");
        }
        if (prompt == null || prompt.isBlank()) {
            throw new BusinessException("委派内容不能为空");
        }
        Long userId = CurrentUserHolder.getUserId();
        if (userId == null) {
            throw new BusinessException(401, "未登录，无法使用子 Agent");
        }
        // 与主对话同源：当前用户激活模型 → ChatModelFactory 构建（工厂内部按配置指纹复用）
        LlmModelConfig config = llmModelService.resolveActiveModelForUser(userId);
        ChatModel model = chatModelFactory.build(config);
        String reply = switch (type) {
            case MAIL -> mailAgent(model).chat(prompt);
            case CLASSIFY -> classifyAgent(model).chat(prompt);
            case RESUME -> resumeAgent(model).chat(prompt);
            case RECRUIT_FLOW -> recruitFlowAgent(model).chat(prompt);
        };
        return reply == null || reply.isBlank() ? "子 Agent 未返回内容，请稍后重试。" : reply;
    }

    // ==================== 各域代理（按模型实例复用） ====================

    private MailAgent mailAgent(ChatModel model) {
        return (MailAgent) assistants.computeIfAbsent(new SubAgentKey(model, SubAgentType.MAIL), key ->
                AiServices.builder(MailAgent.class)
                        .chatModel(model)
                        .tools(mailboxTools)
                        .maxSequentialToolsInvocations(MAX_SUB_AGENT_TOOL_ROUNDS)
                        .build());
    }

    private ClassifyAgent classifyAgent(ChatModel model) {
        return (ClassifyAgent) assistants.computeIfAbsent(new SubAgentKey(model, SubAgentType.CLASSIFY), key ->
                AiServices.builder(ClassifyAgent.class)
                        .chatModel(model)
                        .tools(mailClassifyTools)
                        .maxSequentialToolsInvocations(MAX_SUB_AGENT_TOOL_ROUNDS)
                        .build());
    }

    private ResumeAgent resumeAgent(ChatModel model) {
        return (ResumeAgent) assistants.computeIfAbsent(new SubAgentKey(model, SubAgentType.RESUME), key ->
                AiServices.builder(ResumeAgent.class)
                        .chatModel(model)
                        .tools(resumeTools, resumeImportTools, taskTools)
                        .maxSequentialToolsInvocations(MAX_SUB_AGENT_TOOL_ROUNDS)
                        .build());
    }

    private RecruitFlowAgent recruitFlowAgent(ChatModel model) {
        return (RecruitFlowAgent) assistants.computeIfAbsent(new SubAgentKey(model, SubAgentType.RECRUIT_FLOW), key ->
                AiServices.builder(RecruitFlowAgent.class)
                        .chatModel(model)
                        .tools(jobMatchTools, interviewTools)
                        .maxSequentialToolsInvocations(MAX_SUB_AGENT_TOOL_ROUNDS)
                        .build());
    }

    /** 缓存键：同一 ChatModel 实例下每种类型一个代理（ChatModel 未重写 equals，按引用比较即可） */
    private record SubAgentKey(ChatModel model, SubAgentType type) {
    }
}
