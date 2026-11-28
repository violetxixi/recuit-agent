package com.recruit.agent.service;

import com.recruit.agent.dto.ChatResult;
import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.ConversationCreateRequest;
import com.recruit.conversation.dto.MessageAppendRequest;
import com.recruit.conversation.dto.SessionVO;
import com.recruit.conversation.service.ConversationService;
import com.recruit.mailbox.tool.MailboxTools;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AgentChatService 单元测试：模型调用 + 对话持久化。
 * <p>
 * 工具循环与工具分发已由 LangChain4j AiServices 负责（框架能力，不做单测），
 * 这里只覆盖本类职责：会话创建/续写、落库降级、超时友好提示。
 * ChatModel / MailboxTools / ConversationService 全部 mock，不发起真实模型、IMAP、DB 请求。
 */
@ExtendWith(MockitoExtension.class)
class AgentChatServiceTest {

    @Mock private ChatModel chatModel;
    @Mock private MailboxTools mailboxTools;
    @Mock private ConversationService conversationService;

    private AgentChatService service;

    @BeforeEach
    void setUp() {
        service = new AgentChatService(mailboxTools, conversationService);
        // 新会话默认返回 id=1；lenient 避免个别用例不走 create 时被判定为多余打桩
        lenient().when(conversationService.create(any(ConversationCreateRequest.class)))
                .thenReturn(sessionVO(1L));
    }

    @Test
    void chat_noToolCall_returnsModelTextAndPersists() {
        when(chatModel.chat(any(ChatRequest.class)))
                .thenReturn(response(AiMessage.from("你好，我可以帮你查看邮件")));

        ChatResult result = service.chat(chatModel, "你好", null);

        assertThat(result.getReply()).isEqualTo("你好，我可以帮你查看邮件");
        assertThat(result.getSessionId()).isEqualTo(1L);
        // 新会话：create 内部已写入 USER 消息；助手回复再追加一条
        verify(conversationService).create(any(ConversationCreateRequest.class));
        verify(conversationService).appendMessage(eq(1L), any(MessageAppendRequest.class));
    }

    @Test
    void chat_modelTimeout_returnsFriendlyMessage() {
        when(chatModel.chat(any(ChatRequest.class)))
                .thenThrow(new dev.langchain4j.exception.TimeoutException("request timed out"));

        ChatResult result = service.chat(chatModel, "我有哪些邮件", null);

        assertThat(result.getReply()).contains("超时");
    }

    @Test
    void chat_existingSession_appendsUserAndAssistantMessages() {
        when(chatModel.chat(any(ChatRequest.class)))
                .thenReturn(response(AiMessage.from("这是继续的对话")));

        ChatResult result = service.chat(chatModel, "继续聊", 66L);

        assertThat(result.getSessionId()).isEqualTo(66L);
        assertThat(result.getReply()).isEqualTo("这是继续的对话");
        verify(conversationService, never()).create(any());

        ArgumentCaptor<MessageAppendRequest> captor = ArgumentCaptor.forClass(MessageAppendRequest.class);
        verify(conversationService, times(2)).appendMessage(eq(66L), captor.capture());
        assertThat(captor.getAllValues())
                .extracting(MessageAppendRequest::getRole)
                .containsExactly("USER", "ASSISTANT");
    }

    @Test
    void chat_newSessionPersistFails_stillReturnsReply() {
        when(conversationService.create(any(ConversationCreateRequest.class)))
                .thenThrow(new BusinessException("数据库不可用"));
        when(chatModel.chat(any(ChatRequest.class)))
                .thenReturn(response(AiMessage.from("仍可正常回复")));

        ChatResult result = service.chat(chatModel, "你好", null);

        assertThat(result.getReply()).isEqualTo("仍可正常回复");
        assertThat(result.getSessionId()).isNull();
        verify(conversationService, never()).appendMessage(anyLong(), any());
    }

    private ChatResponse response(AiMessage message) {
        return ChatResponse.builder().aiMessage(message).build();
    }

    private SessionVO sessionVO(Long id) {
        SessionVO vo = new SessionVO();
        vo.setId(id);
        return vo;
    }
}
