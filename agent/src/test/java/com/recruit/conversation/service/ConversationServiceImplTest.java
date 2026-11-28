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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ConversationServiceImpl 单元测试（Mapper 全 mock）。
 * 覆盖：增删改查、分页参数收敛、时间范围解析、归属校验（403）、乐观锁冲突、消息计数原子更新。
 */
@ExtendWith(MockitoExtension.class)
class ConversationServiceImplTest {

    private static final Long ME = 100L;
    private static final Long OTHER = 999L;

    @Mock private ChatSessionMapper sessionMapper;
    @Mock private ChatMessageMapper messageMapper;

    @InjectMocks private ConversationServiceImpl service;

    private MockedStatic<CurrentUserHolder> holderMock;

    @BeforeEach
    void setUp() {
        holderMock = mockStatic(CurrentUserHolder.class);
        holderMock.when(CurrentUserHolder::getUserId).thenReturn(ME);
    }

    @AfterEach
    void tearDown() {
        holderMock.close();
    }

    // ==================== 会话 ====================

    @Test
    void create_withoutContent_usesDefaultTitle() {
        when(sessionMapper.insert(any(ChatSession.class))).thenAnswer(inv -> {
            ChatSession s = inv.getArgument(0);
            s.setId(10L);
            return 1;
        });

        SessionVO vo = service.create(new ConversationCreateRequest());

        assertThat(vo.getId()).isEqualTo(10L);
        assertThat(vo.getTitle()).isEqualTo("新会话");
        assertThat(vo.getStatus()).isEqualTo("ACTIVE");
        assertThat(vo.getMessageCount()).isZero();
        verify(sessionMapper).insert(any(ChatSession.class));
    }

    @Test
    void create_withFirstMessage_insertsMessageAndUpdatesSummary() {
        when(sessionMapper.insert(any(ChatSession.class))).thenAnswer(inv -> {
            ChatSession s = inv.getArgument(0);
            s.setId(11L);
            return 1;
        });
        when(messageMapper.insert(any(ChatMessage.class))).thenAnswer(inv -> {
            ChatMessage m = inv.getArgument(0);
            m.setId(1L);
            return 1;
        });

        ConversationCreateRequest request = new ConversationCreateRequest();
        request.setTitle("面试沟通");
        request.setContent("你好，我想了解面试安排");

        SessionVO vo = service.create(request);

        assertThat(vo.getMessageCount()).isEqualTo(1);
        assertThat(vo.getLastMessagePreview()).contains("面试安排");
        verify(messageMapper).insert(any(ChatMessage.class));
        verify(sessionMapper).updateById(any(ChatSession.class));
    }

    @Test
    void listByUser_returnsPagedResult() {
        ChatSession session = ownedSession(20L);
        when(sessionMapper.selectPage(any(Page.class), any(QueryWrapper.class))).thenAnswer(inv -> {
            Page<ChatSession> page = inv.getArgument(0);
            page.setRecords(List.of(session));
            page.setTotal(1);
            return page;
        });

        PageResult<SessionVO> result = service.listByUser(ME, 1, 10, "ACTIVE", null, null);

        assertThat(result.getTotal()).isEqualTo(1);
        assertThat(result.getRecords()).extracting(SessionVO::getId).containsExactly(20L);
    }

    @Test
    void listByUser_invalidStatus_rejected() {
        assertThatThrownBy(() -> service.listByUser(ME, 1, 10, "DELETED", null, null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("ACTIVE");
    }

    @Test
    void listByUser_invalidTime_rejected() {
        assertThatThrownBy(() -> service.listByUser(ME, 1, 10, null, "2026/01/01", null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("时间格式");
    }

    @Test
    void detail_notFound_rejected() {
        when(sessionMapper.selectById(1L)).thenReturn(null);

        assertThatThrownBy(() -> service.detail(1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("会话不存在");
    }

    @Test
    void detail_otherUsersSession_rejectedWith403() {
        ChatSession session = ownedSession(2L);
        session.setUserId(OTHER);
        when(sessionMapper.selectById(2L)).thenReturn(session);

        assertThatThrownBy(() -> service.detail(2L))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
    }

    @Test
    void detail_returnsMessages() {
        when(sessionMapper.selectById(3L)).thenReturn(ownedSession(3L));
        when(messageMapper.selectList(any(QueryWrapper.class)))
                .thenReturn(List.of(message(1L, 3L, "USER", "你好"), message(2L, 3L, "ASSISTANT", "您好")));

        SessionDetailVO detail = service.detail(3L);

        assertThat(detail.getSession().getId()).isEqualTo(3L);
        assertThat(detail.getMessages()).hasSize(2);
        assertThat(detail.getMessages().get(1).getRole()).isEqualTo("ASSISTANT");
    }

    @Test
    void update_success_bumpsVersionAndFields() {
        ChatSession session = ownedSession(4L);
        when(sessionMapper.selectById(4L)).thenReturn(session);
        when(sessionMapper.updateById(any(ChatSession.class))).thenReturn(1);

        ConversationUpdateRequest request = new ConversationUpdateRequest();
        request.setTitle("新的标题");
        request.setStatus("ARCHIVED");

        SessionVO vo = service.update(4L, request);

        assertThat(vo.getTitle()).isEqualTo("新的标题");
        assertThat(vo.getStatus()).isEqualTo("ARCHIVED");
    }

    @Test
    void update_versionConflict_rejected() {
        when(sessionMapper.selectById(5L)).thenReturn(ownedSession(5L));
        when(sessionMapper.updateById(any(ChatSession.class))).thenReturn(0);

        ConversationUpdateRequest request = new ConversationUpdateRequest();
        request.setTitle("并发修改");

        assertThatThrownBy(() -> service.update(5L, request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("刷新");
    }

    @Test
    void update_withoutFields_rejected() {
        when(sessionMapper.selectById(6L)).thenReturn(ownedSession(6L));

        assertThatThrownBy(() -> service.update(6L, new ConversationUpdateRequest()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("至少");
    }

    @Test
    void delete_removesMessagesThenSession() {
        when(sessionMapper.selectById(7L)).thenReturn(ownedSession(7L));

        service.delete(7L);

        verify(messageMapper).delete(any(QueryWrapper.class));
        verify(sessionMapper).deleteById(7L);
    }

    // ==================== 消息 ====================

    @Test
    void appendMessage_insertsAndBumpsCounter() {
        when(sessionMapper.selectById(8L)).thenReturn(ownedSession(8L));
        when(messageMapper.insert(any(ChatMessage.class))).thenAnswer(inv -> {
            ChatMessage m = inv.getArgument(0);
            m.setId(88L);
            return 1;
        });
        when(sessionMapper.update(any(), any(UpdateWrapper.class))).thenReturn(1);

        MessageAppendRequest request = new MessageAppendRequest();
        request.setRole("user");
        request.setContent("  我的邮件有哪些  ");

        MessageVO vo = service.appendMessage(8L, request);

        assertThat(vo.getId()).isEqualTo(88L);
        assertThat(vo.getRole()).isEqualTo("USER");
        assertThat(vo.getContent()).isEqualTo("我的邮件有哪些");
        verify(sessionMapper).update(any(), any(UpdateWrapper.class));
    }

    @Test
    void appendMessage_invalidRole_rejected() {
        when(sessionMapper.selectById(9L)).thenReturn(ownedSession(9L));

        MessageAppendRequest request = new MessageAppendRequest();
        request.setRole("BOT");
        request.setContent("hi");

        assertThatThrownBy(() -> service.appendMessage(9L, request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("非法的消息角色");
    }

    @Test
    void appendMessage_sessionDeletedDuringWrite_rejected() {
        when(sessionMapper.selectById(12L)).thenReturn(ownedSession(12L));
        when(messageMapper.insert(any(ChatMessage.class))).thenReturn(1);
        when(sessionMapper.update(any(), any(UpdateWrapper.class))).thenReturn(0);

        MessageAppendRequest request = new MessageAppendRequest();
        request.setRole("USER");
        request.setContent("hi");

        assertThatThrownBy(() -> service.appendMessage(12L, request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("会话不存在");
    }

    @Test
    void updateMessage_success() {
        when(sessionMapper.selectById(13L)).thenReturn(ownedSession(13L));
        when(messageMapper.selectById(131L)).thenReturn(message(131L, 13L, "USER", "旧内容"));
        when(messageMapper.updateById(any(ChatMessage.class))).thenReturn(1);

        MessageUpdateRequest request = new MessageUpdateRequest();
        request.setContent("新内容");

        MessageVO vo = service.updateMessage(13L, 131L, request);

        assertThat(vo.getContent()).isEqualTo("新内容");
    }

    @Test
    void updateMessage_belongsToOtherSession_rejected() {
        when(sessionMapper.selectById(14L)).thenReturn(ownedSession(14L));
        when(messageMapper.selectById(141L)).thenReturn(message(141L, 99L, "USER", "别处消息"));

        MessageUpdateRequest request = new MessageUpdateRequest();
        request.setContent("篡改");

        assertThatThrownBy(() -> service.updateMessage(14L, 141L, request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("消息不存在");
    }

    @Test
    void deleteMessage_decrementsCounter() {
        when(sessionMapper.selectById(15L)).thenReturn(ownedSession(15L));
        when(messageMapper.selectById(151L)).thenReturn(message(151L, 15L, "USER", "待删"));

        service.deleteMessage(15L, 151L);

        verify(messageMapper).deleteById(151L);
        verify(sessionMapper).update(any(), any(UpdateWrapper.class));
    }

    @Test
    void listMessages_requiredOwnership() {
        when(sessionMapper.selectById(16L)).thenReturn(null);

        assertThatThrownBy(() -> service.listMessages(16L, 1, 20))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("会话不存在");
        verify(messageMapper, org.mockito.Mockito.never()).selectPage(any(Page.class), any());
    }

    // ==================== 测试数据构造 ====================

    private ChatSession ownedSession(Long id) {
        ChatSession session = new ChatSession();
        session.setId(id);
        session.setUserId(ME);
        session.setTitle("会话" + id);
        session.setStatus("ACTIVE");
        session.setMessageCount(0);
        session.setVersion(0);
        session.setCreateTime(LocalDateTime.now());
        session.setUpdateTime(LocalDateTime.now());
        return session;
    }

    private ChatMessage message(Long id, Long sessionId, String role, String content) {
        ChatMessage message = new ChatMessage();
        message.setId(id);
        message.setSessionId(sessionId);
        message.setUserId(ME);
        message.setRole(role);
        message.setContent(content);
        message.setCreateTime(LocalDateTime.now());
        message.setUpdateTime(LocalDateTime.now());
        return message;
    }
}
