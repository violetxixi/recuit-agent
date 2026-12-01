package com.recruit.llm.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.BusinessException;
import com.recruit.llm.entity.ChatAttachment;
import com.recruit.llm.service.ChatAttachmentService;
import com.recruit.tool.support.AgentToolExecutor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ChatAttachmentTools 单元测试：附件列表精简字段、按需分段读取、参数边界与业务异常兜底。
 * Service 全部 mock，执行器使用真实线程池（daemon），验证工具协议与参数收敛。
 */
@ExtendWith(MockitoExtension.class)
class ChatAttachmentToolsTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock private ChatAttachmentService attachmentService;

    private AgentToolExecutor executor;
    private ChatAttachmentTools tools;

    @BeforeEach
    void setUp() {
        executor = new AgentToolExecutor(objectMapper);
        tools = new ChatAttachmentTools(attachmentService, executor);
    }

    @AfterEach
    void tearDown() {
        executor.shutdown();
    }

    @Test
    void listChatAttachments_returnsBriefRecordsAndClampsLimit() throws Exception {
        ChatAttachment attachment = attachment(9L, "候选人-张三.txt", "候选人张三，5 年 Java 经验");
        when(attachmentService.listRecent(isNull(), eq(50))).thenReturn(List.of(attachment));
        when(attachmentService.summary("候选人张三，5 年 Java 经验")).thenReturn("候选人张三…");

        String json = tools.listChatAttachments(null, 500);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isTrue();
        assertThat(node.get("data").get("count").asInt()).isEqualTo(1);
        JsonNode record = node.get("data").get("records").get(0);
        assertThat(record.get("id").asLong()).isEqualTo(9L);
        assertThat(record.get("fileName").asText()).isEqualTo("候选人-张三.txt");
        assertThat(record.get("fileType").asText()).isEqualTo("txt");
        assertThat(record.get("fileSize").asLong()).isEqualTo(1024L);
        assertThat(record.get("createTime").asText()).isEqualTo("2026-12-01T10:00");
        assertThat(record.get("summary").asText()).isEqualTo("候选人张三…");
        // 列表不返回正文，避免上下文膨胀
        assertThat(record.has("content")).isFalse();
        assertThat(record.has("contentText")).isFalse();
        // limit 超过上限时收敛到 50
        verify(attachmentService).listRecent(isNull(), eq(50));
    }

    @Test
    void listChatAttachments_passesKeywordAndDefaultLimit() throws Exception {
        when(attachmentService.listRecent(eq("简历"), eq(10))).thenReturn(List.of());

        String json = tools.listChatAttachments("简历", null);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isTrue();
        assertThat(node.get("data").get("count").asInt()).isZero();
        verify(attachmentService).listRecent(eq("简历"), eq(10));
    }

    @Test
    void readChatAttachment_returnsWholeShortText() throws Exception {
        ChatAttachment attachment = attachment(9L, "note.txt", "0123456789");
        when(attachmentService.getOwned(9L)).thenReturn(attachment);

        String json = tools.readChatAttachment(9L, null, null);

        JsonNode data = objectMapper.readTree(json).get("data");
        assertThat(data.get("totalChars").asInt()).isEqualTo(10);
        assertThat(data.get("offset").asInt()).isZero();
        assertThat(data.get("returnedChars").asInt()).isEqualTo(10);
        assertThat(data.get("hasMore").asBoolean()).isFalse();
        assertThat(data.get("nextOffset").isNull()).isTrue();
        assertThat(data.get("content").asText()).isEqualTo("0123456789");
    }

    @Test
    void readChatAttachment_supportsPagedReading() throws Exception {
        ChatAttachment attachment = attachment(9L, "long.txt", "0123456789ABCDEFGHIJKLMNOPQRST");
        when(attachmentService.getOwned(9L)).thenReturn(attachment);

        String json = tools.readChatAttachment(9L, 10, 5);

        JsonNode data = objectMapper.readTree(json).get("data");
        assertThat(data.get("totalChars").asInt()).isEqualTo(30);
        assertThat(data.get("offset").asInt()).isEqualTo(10);
        assertThat(data.get("returnedChars").asInt()).isEqualTo(5);
        assertThat(data.get("content").asText()).isEqualTo("ABCDE");
        assertThat(data.get("hasMore").asBoolean()).isTrue();
        assertThat(data.get("nextOffset").asInt()).isEqualTo(15);
    }

    @Test
    void readChatAttachment_clampsMaxCharsToUpperBound() throws Exception {
        ChatAttachment attachment = attachment(9L, "huge.txt", "a".repeat(20_000));
        when(attachmentService.getOwned(9L)).thenReturn(attachment);

        String json = tools.readChatAttachment(9L, 0, 999_999);

        JsonNode data = objectMapper.readTree(json).get("data");
        assertThat(data.get("returnedChars").asInt()).isEqualTo(12_000);
        assertThat(data.get("hasMore").asBoolean()).isTrue();
        assertThat(data.get("nextOffset").asInt()).isEqualTo(12_000);
    }

    @Test
    void readChatAttachment_offsetBeyondEnd_returnsEmptyTail() throws Exception {
        ChatAttachment attachment = attachment(9L, "short.txt", "abc");
        when(attachmentService.getOwned(9L)).thenReturn(attachment);

        String json = tools.readChatAttachment(9L, 100, 10);

        JsonNode data = objectMapper.readTree(json).get("data");
        assertThat(data.get("offset").asInt()).isEqualTo(3);
        assertThat(data.get("returnedChars").asInt()).isZero();
        assertThat(data.get("hasMore").asBoolean()).isFalse();
        assertThat(data.get("content").asText()).isEmpty();
    }

    @Test
    void readChatAttachment_serviceError_returnsFailureProtocol() throws Exception {
        when(attachmentService.getOwned(isNull()))
                .thenThrow(new BusinessException("附件不存在或无权访问"));

        String json = tools.readChatAttachment(null, 0, 10);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isFalse();
        assertThat(node.get("message").asText()).isEqualTo("附件不存在或无权访问");
    }

    // ==================== 测试数据 ====================

    private ChatAttachment attachment(Long id, String fileName, String content) {
        ChatAttachment attachment = new ChatAttachment();
        attachment.setId(id);
        attachment.setUserId(7L);
        attachment.setFileName(fileName);
        attachment.setFileType("txt");
        attachment.setFileSize(1024L);
        attachment.setContentText(content);
        attachment.setCreateTime(LocalDateTime.of(2026, 12, 1, 10, 0));
        return attachment;
    }
}
