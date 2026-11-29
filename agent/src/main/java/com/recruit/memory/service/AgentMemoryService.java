package com.recruit.memory.service;

import com.recruit.conversation.dto.PageResult;
import com.recruit.memory.dto.MemoryUpdateRequest;
import com.recruit.memory.entity.AgentMemory;

import java.util.List;

/**
 * Agent 分层记忆服务。
 * <p>
 * 对外职责分两类：
 * <ol>
 *   <li><b>对话链路</b>：生成回复前 {@link #buildContext} 检索并拼装记忆上下文；
 *       本轮结束后 {@link #captureAsync} 异步捕获短期记忆与抽取出的偏好/事实；</li>
 *   <li><b>记忆管理</b>：用户查看、编辑、删除、标记永久、导出、清空全部记忆。</li>
 * </ol>
 * 所有管理操作都按 JWT 中的 userId 做行级隔离，ROOT 也不能跨用户访问。
 */
public interface AgentMemoryService {

    /**
     * 生成回复前检索记忆并拼装成提示词片段。
     * <p>
     * 包含三层：当前会话最近若干轮短期对话、与本次输入相关的长期偏好、关键信息。
     * 任何异常都降级为空串（不注入记忆），绝不阻断对话。
     *
     * @param userId    当前用户 id（异步线程没有 SecurityContext，必须显式传入）
     * @param sessionId 当前会话 id；为空时只检索跨会话的长期偏好与关键信息
     * @param query     用户本轮输入，用于关键词相关性匹配
     * @return 可直接拼在用户输入前的记忆上下文；无可用记忆时返回空串
     */
    String buildContext(Long userId, Long sessionId, String query);

    /** 异步捕获本轮对话（线程池写库，不阻塞对话返回；失败只记日志） */
    void captureAsync(Long userId, Long sessionId, String userInput, String reply);

    /** 同步捕获（供异步任务与单元测试调用） */
    void capture(Long userId, Long sessionId, String userInput, String reply);

    /** 用户维度分页查询（可按类型/关键词过滤，按永久、重要度、更新时间倒序） */
    PageResult<AgentMemory> list(String type, String keyword, int page, int size);

    /** 记忆详情（非本人 403） */
    AgentMemory get(Long id);

    /** 编辑记忆内容/重要度/永久保留标记（非本人 403） */
    AgentMemory update(Long id, MemoryUpdateRequest request);

    /** 删除单条记忆（非本人 403） */
    void delete(Long id);

    /** 导出当前用户全部记忆（用于前端生成 JSON 文件下载） */
    List<AgentMemory> exportAll();

    /** 清空当前用户全部记忆，返回删除条数 */
    int clearAll();

    /**
     * 清理过期记忆：非永久长期记忆 90 天未访问即删除。
     *
     * @return 删除条数
     */
    int cleanupExpired();
}
