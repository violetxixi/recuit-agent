package com.recruit.llm.service;

import com.recruit.llm.dto.LlmChatRequest;
import com.recruit.llm.dto.LlmChatResponse;
import com.recruit.llm.dto.LlmModelSaveRequest;
import com.recruit.llm.dto.LlmModelTestRequest;
import com.recruit.llm.entity.LlmModelConfig;

import java.util.List;

/**
 * LLM 模型管理服务接口。
 * <p>
 * 模型只有两种可见范围：
 * - PLATFORM（系统共享）：仅 ROOT 可录入/编辑/删除，所有登录用户可见可用；
 * - PRIVATE（私有）：仅创建者本人可见、可编辑、可使用，其他用户（含 ROOT）不可访问。
 */
public interface LlmModelService {

    /** 列出当前用户可见的模型：系统共享 + 本人私有；categoryId 可选；返回前 apiKey 已脱敏 */
    List<LlmModelConfig> list(Long categoryId);

    /** 查单个（不可见 → 403；返回前 apiKey 已脱敏） */
    LlmModelConfig getById(Long id);

    /** 新增模型：ROOT 默认录入共享模型（可指定私有），普通用户强制私有 */
    LlmModelConfig create(LlmModelSaveRequest request);

    /** 更新模型（apiKey 为空或为脱敏占位符 **** 时不修改原密钥） */
    LlmModelConfig update(Long id, LlmModelSaveRequest request);

    /** 删除模型（共享模型仅 ROOT 可删、私有模型仅创建者可删；系统默认共享模型不可删） */
    void delete(Long id);

    /** 切换当前用户自己的激活模型（不影响其他用户），并即时生效 */
    void activate(Long id);

    /** 连接测试：用入参的地址/密钥/模型调 /models */
    LlmClient.TestResult test(LlmModelTestRequest request);

    /** 用当前用户激活的模型发一条消息，返回会话 id + 回复文本（对话内容落库） */
    LlmChatResponse chat(LlmChatRequest request);

    /**
     * 流式对话：逐 token 回调 sink，最终由 sink.done/error 结束。
     * 持久化、占位消息、客户端取消等语义与 {@link #chat} 一致。
     */
    void chatStream(LlmChatRequest request, com.recruit.llm.stream.ChatStreamSink sink);

    /** 获取当前用户激活的模型（无个人激活时回退系统默认共享模型） */
    LlmModelConfig getCurrent();

    /**
     * 按指定用户解析可用模型：优先该用户激活的模型，其次系统默认共享模型。
     * <p>
     * 供异步线程使用（如邮件自动分类），这类线程没有 SecurityContext，
     * 不能依赖 {@code CurrentUserHolder}。无可用模型时抛业务异常，由调用方降级处理。
     */
    LlmModelConfig resolveActiveModelForUser(Long userId);

    /**
     * 按模型标识（model_id）解析当前用户可见且启用的模型；找不到或不可见时返回 null。
     * <p>
     * 供需要指定专用模型的异步任务使用（如邮件自动分类），不影响用户全局激活模型。
     */
    LlmModelConfig resolveVisibleModelForUser(Long userId, String modelId);
}
