package com.recruit.agent.service;

import com.recruit.agent.dto.ChatResult;
import com.recruit.agent.tool.AgentDelegationTools;
import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.ConversationCreateRequest;
import com.recruit.conversation.dto.MessageAppendRequest;
import com.recruit.conversation.dto.MessageVO;
import com.recruit.conversation.dto.SessionVO;
import com.recruit.conversation.service.ConversationService;
import com.recruit.interview.tool.InterviewTools;
import com.recruit.llm.tool.ChatAttachmentTools;
import com.recruit.mailbox.tool.MailboxTools;
import com.recruit.mailclassify.tool.MailClassifyTools;
import com.recruit.personaltool.support.PersonalToolProvider;
import com.recruit.resume.tool.JobMatchTools;
import com.recruit.resume.tool.ResumeImportTools;
import com.recruit.task.tool.TaskTools;
import com.recruit.memory.service.AgentMemoryService;
import com.recruit.resume.tool.ResumeTools;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.exception.InternalServerException;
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
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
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
    @Mock private MailClassifyTools mailClassifyTools;
    @Mock private ResumeTools resumeTools;
    @Mock private ResumeImportTools resumeImportTools;
    @Mock private ChatAttachmentTools chatAttachmentTools;
    @Mock private JobMatchTools jobMatchTools;
    @Mock private InterviewTools interviewTools;
    @Mock private TaskTools taskTools;
    @Mock private AgentDelegationTools delegationTools;
    @Mock private PersonalToolProvider personalToolProvider;
    @Mock private ConversationService conversationService;
    @Mock private AgentMemoryService memoryService;

    private AgentChatService service;

    @BeforeEach
    void setUp() {
        service = new AgentChatService(mailboxTools, mailClassifyTools, resumeTools, resumeImportTools,
                chatAttachmentTools, jobMatchTools, interviewTools, taskTools, delegationTools, personalToolProvider,
                conversationService, memoryService, new AgentIntentRouter(), code -> true, true);
        // 新会话默认返回 id=1；lenient 避免个别用例不走 create 时被判定为多余打桩
        lenient().when(conversationService.create(any(ConversationCreateRequest.class)))
                .thenReturn(sessionVO(1L));
        // 占位消息返回 id=100，走"原地更新占位"路径，避免测试里多追加一条助手消息
        lenient().when(conversationService.appendMessage(anyLong(), any(MessageAppendRequest.class)))
                .thenReturn(messageVO(100L));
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
    void chat_gatewayTimeout_persistsFriendlyMessage() {
        // Cloudflare 524 在 LangChain4j 中映射为 InternalServerException
        when(chatModel.chat(any(ChatRequest.class)))
                .thenThrow(mock(InternalServerException.class));

        ChatResult result = service.chat(chatModel, "列出最新邮件", null);

        assertThat(result.getReply()).contains("524");
        ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
        verify(conversationService).updateAssistantMessage(eq(1L), eq(100L), content.capture());
        assertThat(content.getValue()).contains("524");
    }

    @Test
    void chat_blankModelReply_persistsFallbackMessage() {
        when(chatModel.chat(any(ChatRequest.class)))
                .thenReturn(response(AiMessage.from(" ")));

        ChatResult result = service.chat(chatModel, "你好", null);

        assertThat(result.getReply()).contains("未返回内容");
        ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
        verify(conversationService).updateAssistantMessage(eq(1L), eq(100L), content.capture());
        assertThat(content.getValue()).contains("未返回内容");
    }

    @Test
    void chat_existingSession_appendsUserAndAssistantMessages() {        when(chatModel.chat(any(ChatRequest.class)))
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

    @Test
    void chat_injectsMemoryContextAndCapturesRound() {
        // 记忆检索命中：buildContext 返回非空片段（测试环境没有 SecurityContext，userId 为 null）
        when(memoryService.buildContext(isNull(), eq(1L), eq("你好")))
                .thenReturn("【记忆上下文】用户偏好：用中文回答");
        when(chatModel.chat(any(ChatRequest.class)))
                .thenReturn(response(AiMessage.from("收到")));

        ChatResult result = service.chat(chatModel, "你好", null);

        assertThat(result.getReply()).isEqualTo("收到");
        // 本轮完成后必须异步捕获记忆（丢进记忆线程池，不阻塞对话）
        verify(memoryService).captureAsync(isNull(), eq(1L), eq("你好"), eq("收到"));
    }

    @Test
    void chat_memoryFailure_doesNotBreakReply() {
        // 记忆检索异常必须降级为"无记忆"，不能影响正常回复
        when(memoryService.buildContext(any(), any(), any()))
                .thenThrow(new RuntimeException("memory store down"));
        when(chatModel.chat(any(ChatRequest.class)))
                .thenReturn(response(AiMessage.from("正常回复")));

        ChatResult result = service.chat(chatModel, "你好", null);

        assertThat(result.getReply()).isEqualTo("正常回复");
    }

    private ChatResponse response(AiMessage message) {
        return ChatResponse.builder().aiMessage(message).build();
    }

    private SessionVO sessionVO(Long id) {
        SessionVO vo = new SessionVO();
        vo.setId(id);
        return vo;
    }

    private MessageVO messageVO(Long id) {
        MessageVO vo = new MessageVO();
        vo.setId(id);
        return vo;
    }
}
