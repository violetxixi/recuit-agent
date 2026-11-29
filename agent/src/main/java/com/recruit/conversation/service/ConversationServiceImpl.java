package com.recruit.conversation.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.ConversationCreateRequest;
import com.recruit.conversation.dto.ConversationUpdateRequest;
import com.recruit.conversation.dto.MessageAppendRequest;
import com.recruit.conversation.dto.MessageUpdateRequest;
import com.recruit.conversation.dto.MessageVO;
import com.recruit.conversation.dto.PageResult;
import com.recruit.conversation.dto.SessionDetailVO;
import com.recruit.conversation.dto.SessionVO;
import com.recruit.conversation.entity.ChatMessage;
import com.recruit.conversation.entity.ChatSession;
import com.recruit.conversation.mapper.ChatMessageMapper;
import com.recruit.conversation.mapper.ChatSessionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 对话持久化实现。
 * <p>
 * 关键设计：
 * <ul>
 *   <li>SQL 安全：所有条件都通过 QueryWrapper/UpdateWrapper 参数化，禁止字符串拼接用户输入；</li>
 *   <li>会话计数：message_count 用 SQL 自增/自减（message_count = message_count + 1），
 *       并发追加不会丢计数；</li>
 *   <li>会话更新：chat_session 带 @Version，MyBatis-Plus 乐观锁防止并发覆盖；</li>
 *   <li>归属校验：所有按 id 的读写都先校验 session.user_id == 当前登录用户，防越权；</li>
 *   <li>异常处理：数据库异常统一转成 BusinessException（可读提示），不向前端抛栈。</li>
 * </ul>
 */
@Service
public class ConversationServiceImpl implements ConversationService {

    private static final Logger log = LoggerFactory.getLogger(ConversationServiceImpl.class);

    private static final String STATUS_ACTIVE = "ACTIVE";
    private static final String STATUS_ARCHIVED = "ARCHIVED";
    private static final Set<String> ALLOWED_STATUS = Set.of(STATUS_ACTIVE, STATUS_ARCHIVED);
    private static final Set<String> ALLOWED_ROLES = Set.of("USER", "ASSISTANT", "SYSTEM", "TOOL");
    private static final String DEFAULT_TITLE = "新会话";
    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int PREVIEW_LENGTH = 120;

    private final ChatSessionMapper sessionMapper;
    private final ChatMessageMapper messageMapper;

    public ConversationServiceImpl(ChatSessionMapper sessionMapper, ChatMessageMapper messageMapper) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
    }

    // ==================== 会话 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SessionVO create(ConversationCreateRequest request) {
        Long userId = currentUserId();
        LocalDateTime now = LocalDateTime.now();

        ChatSession session = new ChatSession();
        session.setUserId(userId);
        session.setTitle(normalizeTitle(request == null ? null : request.getTitle()));
        session.setStatus(STATUS_ACTIVE);
        session.setMessageCount(0);
        session.setVersion(0);
        session.setCreateTime(now);
        session.setUpdateTime(now);

        try {
            sessionMapper.insert(session);
            // 可选：创建时带第一条用户消息
            if (request != null && request.getContent() != null && !request.getContent().isBlank()) {
                String content = request.getContent().trim();
                ChatMessage message = buildMessage(session.getId(), userId, "USER", content, now);
                messageMapper.insert(message);
                session.setMessageCount(1);
                session.setLastMessagePreview(preview(content));
                session.setLastMessageAt(now);
                sessionMapper.updateById(session);
            }
        } catch (DataAccessException e) {
            log.error("创建会话失败 userId={}", userId, e);
            throw new BusinessException("对话保存失败，请稍后重试");
        }
        return SessionVO.from(session);
    }

    @Override
    public PageResult<SessionVO> listByUser(Long userId, int page, int size,
                                            String status, String startTime, String endTime) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        int pageNo = normalizePage(page);
        int pageSize = normalizeSize(size);
        // 只传日期时：start=当天 0 点；end=次日 0 点（配合 lt，等价于包含当天）
        LocalDateTime start = parseTime(startTime, false);
        LocalDateTime end = parseTime(endTime, true);

        QueryWrapper<ChatSession> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId);
        if (status != null && !status.isBlank()) {
            String normalized = status.trim().toUpperCase();
            if (!ALLOWED_STATUS.contains(normalized)) {
                throw new BusinessException("会话状态只能是 ACTIVE 或 ARCHIVED");
            }
            wrapper.eq("status", normalized);
        }
        if (start != null) {
            wrapper.ge("create_time", start);
        }
        if (end != null) {
            wrapper.lt("create_time", end);
        }
        wrapper.orderByDesc("update_time").orderByDesc("id");

        try {
            Page<ChatSession> result = sessionMapper.selectPage(new Page<>(pageNo, pageSize), wrapper);
            List<SessionVO> records = result.getRecords().stream()
                    .map(SessionVO::from)
                    .collect(Collectors.toList());
            return new PageResult<>(pageNo, pageSize, result.getTotal(), records);
        } catch (DataAccessException e) {
            log.error("分页查询会话失败 userId={}", userId, e);
            throw new BusinessException("对话查询失败，请稍后重试");
        }
    }

    @Override
    public SessionDetailVO detail(Long sessionId) {
        ChatSession session = requireOwnedSession(sessionId);
        List<ChatMessage> messages = messageMapper.selectList(new QueryWrapper<ChatMessage>()
                .eq("session_id", sessionId)
                .orderByAsc("id"));
        List<MessageVO> messageVOs = messages.stream().map(MessageVO::from).collect(Collectors.toList());
        return new SessionDetailVO(SessionVO.from(session), messageVOs);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SessionVO update(Long sessionId, ConversationUpdateRequest request) {
        Long userId = currentUserId();
        ChatSession session = requireOwnedSession(sessionId, userId);
        if (request == null || (request.getTitle() == null && request.getStatus() == null)) {
            throw new BusinessException("请至少修改标题或状态");
        }
        if (request.getTitle() != null) {
            session.setTitle(normalizeTitle(request.getTitle()));
        }
        if (request.getStatus() != null) {
            String normalized = request.getStatus().trim().toUpperCase();
            if (!ALLOWED_STATUS.contains(normalized)) {
                throw new BusinessException("会话状态只能是 ACTIVE 或 ARCHIVED");
            }
            session.setStatus(normalized);
        }
        session.setUpdateTime(LocalDateTime.now());

        try {
            int rows = sessionMapper.updateById(session);
            if (rows == 0) {
                // 乐观锁未命中：说明期间已有其他写操作更新了该会话
                throw new BusinessException("会话已被其他操作修改，请刷新后重试");
            }
        } catch (DataAccessException e) {
            log.error("更新会话失败 sessionId={}, userId={}", sessionId, userId, e);
            throw new BusinessException("对话更新失败，请稍后重试");
        }
        return SessionVO.from(session);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long sessionId) {
        Long userId = currentUserId();
        requireOwnedSession(sessionId, userId);
        try {
            // 显式级联删除，不依赖外键（本地开发库可能未启用外键约束）
            messageMapper.delete(new QueryWrapper<ChatMessage>().eq("session_id", sessionId));
            sessionMapper.deleteById(sessionId);
        } catch (DataAccessException e) {
            log.error("删除会话失败 sessionId={}, userId={}", sessionId, userId, e);
            throw new BusinessException("对话删除失败，请稍后重试");
        }
    }

    // ==================== 消息 ====================

    @Override
    public PageResult<MessageVO> listMessages(Long sessionId, int page, int size) {
        Long userId = currentUserId();
        requireOwnedSession(sessionId, userId);
        int pageNo = normalizePage(page);
        int pageSize = normalizeSize(size);

        try {
            Page<ChatMessage> result = messageMapper.selectPage(new Page<>(pageNo, pageSize),
                    new QueryWrapper<ChatMessage>().eq("session_id", sessionId).orderByAsc("id"));
            List<MessageVO> records = result.getRecords().stream()
                    .map(MessageVO::from)
                    .collect(Collectors.toList());
            return new PageResult<>(pageNo, pageSize, result.getTotal(), records);
        } catch (DataAccessException e) {
            log.error("分页查询消息失败 sessionId={}, userId={}", sessionId, userId, e);
            throw new BusinessException("消息查询失败，请稍后重试");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public MessageVO appendMessage(Long sessionId, MessageAppendRequest request) {
        Long userId = currentUserId();
        requireOwnedSession(sessionId, userId);

        String role = request.getRole() == null ? "" : request.getRole().trim().toUpperCase();
        if (!ALLOWED_ROLES.contains(role)) {
            throw new BusinessException("非法的消息角色：" + request.getRole());
        }
        String content = request.getContent() == null ? "" : request.getContent().trim();
        if (content.isEmpty()) {
            throw new BusinessException("消息内容不能为空");
        }

        LocalDateTime now = LocalDateTime.now();
        ChatMessage message = buildMessage(sessionId, userId, role, content, now);
        try {
            messageMapper.insert(message);
            // 消息计数与最近消息摘要用 SQL 原子更新，天然支持并发追加
            int rows = bumpSessionAfterAppend(sessionId, userId, content, now);
            if (rows == 0) {
                throw new BusinessException("会话不存在或已被删除");
            }
        } catch (DataAccessException e) {
            log.error("追加消息失败 sessionId={}, userId={}", sessionId, userId, e);
            throw new BusinessException("消息保存失败，请稍后重试");
        }
        return MessageVO.from(message);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateAssistantMessage(Long sessionId, Long messageId, String content) {
        Long userId = currentUserId();
        requireOwnedSession(sessionId, userId);
        ChatMessage message = requireOwnedMessage(sessionId, messageId, userId);
        if (!"ASSISTANT".equals(message.getRole())) {
            throw new BusinessException("只能更新助手消息");
        }
        String normalized = content == null ? "" : content.trim();
        if (normalized.isEmpty()) {
            throw new BusinessException("消息内容不能为空");
        }

        LocalDateTime now = LocalDateTime.now();
        message.setContent(normalized);
        message.setUpdateTime(now);
        try {
            int rows = messageMapper.updateById(message);
            if (rows == 0) {
                throw new BusinessException("消息已被删除，请刷新后重试");
            }
            // 占位消息就是当前最后一条：同步刷新会话预览/时间，避免列表一直显示"正在生成回复…"
            UpdateWrapper<ChatSession> wrapper = new UpdateWrapper<>();
            wrapper.eq("id", sessionId)
                    .eq("user_id", userId)
                    .setSql("version = version + 1")
                    .set("last_message_preview", preview(normalized))
                    .set("last_message_at", now)
                    .set("update_time", now);
            sessionMapper.update(null, wrapper);
        } catch (DataAccessException e) {
            log.error("更新助手消息失败 messageId={}, userId={}", messageId, userId, e);
            throw new BusinessException("消息更新失败，请稍后重试");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public MessageVO updateMessage(Long sessionId, Long messageId, MessageUpdateRequest request) {
        Long userId = currentUserId();
        requireOwnedSession(sessionId, userId);
        ChatMessage message = requireOwnedMessage(sessionId, messageId, userId);

        String content = request.getContent() == null ? "" : request.getContent().trim();
        if (content.isEmpty()) {
            throw new BusinessException("消息内容不能为空");
        }
        message.setContent(content);
        message.setUpdateTime(LocalDateTime.now());
        try {
            int rows = messageMapper.updateById(message);
            if (rows == 0) {
                throw new BusinessException("消息已被删除，请刷新后重试");
            }
        } catch (DataAccessException e) {
            log.error("更新消息失败 messageId={}, userId={}", messageId, userId, e);
            throw new BusinessException("消息更新失败，请稍后重试");
        }
        return MessageVO.from(message);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteMessage(Long sessionId, Long messageId) {
        Long userId = currentUserId();
        requireOwnedSession(sessionId, userId);
        requireOwnedMessage(sessionId, messageId, userId);

        try {
            messageMapper.deleteById(messageId);
            // 原子递减，GREATEST 防止脏数据导致负数
            UpdateWrapper<ChatSession> wrapper = new UpdateWrapper<>();
            wrapper.eq("id", sessionId)
                    .eq("user_id", userId)
                    .setSql("message_count = GREATEST(message_count - 1, 0)")
                    .setSql("version = version + 1")
                    .set("update_time", LocalDateTime.now());
            sessionMapper.update(null, wrapper);
        } catch (DataAccessException e) {
            log.error("删除消息失败 messageId={}, userId={}", messageId, userId, e);
            throw new BusinessException("消息删除失败，请稍后重试");
        }
    }

    // ==================== 私有辅助 ====================

    private Long currentUserId() {
        Long userId = CurrentUserHolder.getUserId();
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        return userId;
    }

    private ChatSession requireOwnedSession(Long sessionId) {
        return requireOwnedSession(sessionId, currentUserId());
    }

    private ChatSession requireOwnedSession(Long sessionId, Long userId) {
        if (sessionId == null) {
            throw new BusinessException("会话 id 不能为空");
        }
        ChatSession session;
        try {
            session = sessionMapper.selectById(sessionId);
        } catch (DataAccessException e) {
            log.error("查询会话失败 sessionId={}", sessionId, e);
            throw new BusinessException("对话查询失败，请稍后重试");
        }
        if (session == null) {
            throw new BusinessException("会话不存在");
        }
        if (!userId.equals(session.getUserId())) {
            // 对非本人会话统一按"无权访问"处理，避免泄露是否存在
            throw new BusinessException(403, "无权访问该会话");
        }
        return session;
    }

    private ChatMessage requireOwnedMessage(Long sessionId, Long messageId, Long userId) {
        if (messageId == null) {
            throw new BusinessException("消息 id 不能为空");
        }
        ChatMessage message;
        try {
            message = messageMapper.selectById(messageId);
        } catch (DataAccessException e) {
            log.error("查询消息失败 messageId={}", messageId, e);
            throw new BusinessException("消息查询失败，请稍后重试");
        }
        if (message == null
                || !sessionId.equals(message.getSessionId())
                || !userId.equals(message.getUserId())) {
            throw new BusinessException("消息不存在");
        }
        return message;
    }

    /** 追加消息后原子更新会话计数/摘要；delta 固定为 +1，不涉及用户输入拼接 */
    private int bumpSessionAfterAppend(Long sessionId, Long userId, String content, LocalDateTime now) {
        UpdateWrapper<ChatSession> wrapper = new UpdateWrapper<>();
        wrapper.eq("id", sessionId)
                .eq("user_id", userId)
                .setSql("message_count = message_count + 1")
                .setSql("version = version + 1")
                .set("last_message_at", now)
                .set("last_message_preview", preview(content))
                .set("update_time", now);
        return sessionMapper.update(null, wrapper);
    }

    private ChatMessage buildMessage(Long sessionId, Long userId, String role, String content, LocalDateTime now) {
        ChatMessage message = new ChatMessage();
        message.setSessionId(sessionId);
        message.setUserId(userId);
        message.setRole(role);
        message.setContent(content);
        message.setCreateTime(now);
        message.setUpdateTime(now);
        return message;
    }

    private String normalizeTitle(String title) {
        if (title == null || title.isBlank()) {
            return DEFAULT_TITLE;
        }
        return title.trim();
    }

    private String preview(String content) {
        String flat = content.replaceAll("\\s+", " ").trim();
        return flat.length() <= PREVIEW_LENGTH ? flat : flat.substring(0, PREVIEW_LENGTH) + "…";
    }

    private int normalizePage(int page) {
        return Math.max(page, 1);
    }

    private int normalizeSize(int size) {
        if (size <= 0) {
            return DEFAULT_PAGE_SIZE;
        }
        return Math.min(size, MAX_PAGE_SIZE);
    }

    /**
     * 解析时间参数，兼容 yyyy-MM-dd / yyyy-MM-dd HH:mm:ss / ISO-8601。
     * 只传日期时：start=当天 0 点；end=次日 0 点（配合 lt 使用，语义为包含当天）。
     */
    private LocalDateTime parseTime(String value, boolean endBoundary) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.trim();
        try {
            if (text.length() == 10) {
                LocalDate date = LocalDate.parse(text);
                return endBoundary ? date.plusDays(1).atStartOfDay() : date.atStartOfDay();
            }
            String normalized = text.contains("T") ? text : text.replace(' ', 'T');
            return LocalDateTime.parse(normalized);
        } catch (DateTimeParseException e) {
            throw new BusinessException("时间格式不正确，应为 yyyy-MM-dd 或 yyyy-MM-dd HH:mm:ss");
        }
    }
}
