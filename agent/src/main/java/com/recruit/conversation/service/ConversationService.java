package com.recruit.conversation.service;

import com.recruit.conversation.dto.ConversationCreateRequest;
import com.recruit.conversation.dto.ConversationUpdateRequest;
import com.recruit.conversation.dto.MessageAppendRequest;
import com.recruit.conversation.dto.MessageUpdateRequest;
import com.recruit.conversation.dto.MessageVO;
import com.recruit.conversation.dto.PageResult;
import com.recruit.conversation.dto.SessionDetailVO;
import com.recruit.conversation.dto.SessionVO;

/**
 * 对话持久化统一接口（上层业务只依赖该接口，不直接接触 Mapper / SQL）。
 * <p>
 * 权限模型：会话与消息均为用户私有，所有单条操作都会校验归属，非本人一律 403。
 * 分层目的：Controller / 未来的聊天编排（AgentChatService）都通过本接口读写对话，
 * 后续替换存储介质（如迁移到分库或外部存储）时无需改动调用方。
 */
public interface ConversationService {

    /** 新增会话；content 非空时作为第一条 USER 消息写入 */
    SessionVO create(ConversationCreateRequest request);

    /**
     * 按用户 + 时间范围分页查询会话列表（按最近更新时间倒序）。
     *
     * @param userId    用户 id（Controller 从 JWT 取，禁止前端传入）
     * @param page      页码，从 1 开始
     * @param size      每页条数，最大 100
     * @param status    可选：ACTIVE / ARCHIVED
     * @param startTime 可选：创建时间下界（yyyy-MM-dd 或 yyyy-MM-dd HH:mm:ss）
     * @param endTime   可选：创建时间上界（开区间；只传日期时自动按次日 0 点，即包含当天）
     */
    PageResult<SessionVO> listByUser(Long userId, int page, int size,
                                     String status, String startTime, String endTime);

    /** 会话详情（含全部消息，按时间正序） */
    SessionDetailVO detail(Long sessionId);

    /** 更新会话标题/状态（乐观锁，版本冲突时提示刷新） */
    SessionVO update(Long sessionId, ConversationUpdateRequest request);

    /** 删除会话及其全部消息 */
    void delete(Long sessionId);

    /** 分页查询会话内消息（按 id 正序） */
    PageResult<MessageVO> listMessages(Long sessionId, int page, int size);

    /** 追加一条消息，并原子更新会话消息数与最近消息摘要 */
    MessageVO appendMessage(Long sessionId, MessageAppendRequest request);

    /** 更新单条消息内容 */
    MessageVO updateMessage(Long sessionId, Long messageId, MessageUpdateRequest request);

    /**
     * 更新助手消息内容（Agent 场景的"正在生成"占位消息原地替换）。
     * <p>
     * 与 {@link #updateMessage} 的区别：同时刷新会话的最后消息摘要/时间，
     * 保证左侧会话列表不会一直停留在占位文案上。
     */
    void updateAssistantMessage(Long sessionId, Long messageId, String content);

    /** 删除单条消息，并原子递减会话消息数 */
    void deleteMessage(Long sessionId, Long messageId);
}
