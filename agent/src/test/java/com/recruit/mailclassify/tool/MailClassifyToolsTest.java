package com.recruit.mailclassify.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.conversation.dto.PageResult;
import com.recruit.mailclassify.dto.MailClassificationDetailVO;
import com.recruit.mailclassify.dto.MailClassificationVO;
import com.recruit.mailclassify.dto.MailboxBriefVO;
import com.recruit.mailclassify.dto.SyncedMailBriefVO;
import com.recruit.mailclassify.service.MailClassifyService;
import com.recruit.tool.support.AgentToolExecutor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * MailClassifyTools 单元测试：列表精简字段、详情正文截断、审核参数校验、非法 id 兜底。
 * Service 全部 mock，执行器使用真实线程池（daemon），验证工具协议与参数边界。
 */
@ExtendWith(MockitoExtension.class)
class MailClassifyToolsTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock private MailClassifyService service;

    private AgentToolExecutor executor;
    private MailClassifyTools tools;

    @BeforeEach
    void setUp() {
        executor = new AgentToolExecutor(objectMapper);
        tools = new MailClassifyTools(service, executor);
    }

    @AfterEach
    void tearDown() {
        executor.shutdown();
    }

    @Test
    void listMailClassifications_returnsCompactRecords() throws Exception {
        MailClassificationVO vo = new MailClassificationVO();
        vo.setId(11L);
        vo.setMailId(22L);
        vo.setSubject("应聘 Java 开发");
        vo.setStatus("PENDING_REVIEW");
        vo.setConfidence(0.6D);
        when(service.records("PENDING_REVIEW", 1, 10))
                .thenReturn(new PageResult<>(1, 10, 1L, List.of(vo)));

        String json = tools.listMailClassifications("PENDING_REVIEW", 10);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isTrue();
        assertThat(node.get("data").get("total").asLong()).isEqualTo(1L);
        JsonNode record = node.get("data").get("records").get(0);
        assertThat(record.get("id").asLong()).isEqualTo(11L);
        assertThat(record.get("subject").asText()).isEqualTo("应聘 Java 开发");
        // 列表不返回正文，避免上下文膨胀
        assertThat(record.has("body")).isFalse();
    }

    @Test
    void listMailClassifications_limitIsClampedToMax() {
        when(service.records(isNull(), eq(1), eq(50)))
                .thenReturn(new PageResult<>(1, 50, 0L, List.of()));

        String json = tools.listMailClassifications(null, 999);

        assertThat(json).contains("\"success\":true");
        verify(service).records(isNull(), eq(1), eq(50));
    }

    @Test
    void getMailClassificationDetail_truncatesLongBody() throws Exception {
        MailClassificationDetailVO detail = new MailClassificationDetailVO();
        detail.setId(11L);
        detail.setSubject("应聘");
        detail.setBody("正".repeat(2500));
        when(service.detail(11L)).thenReturn(detail);

        String json = tools.getMailClassificationDetail(11L);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isTrue();
        String body = node.get("data").get("body").asText();
        assertThat(body).contains("正文过长已截断");
        assertThat(body.length()).isLessThan(2500);
    }

    @Test
    void reviewMailClassification_nullIsResume_returnsErrorAndSkipsService() throws Exception {
        String json = tools.reviewMailClassification(11L, null);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isFalse();
        assertThat(node.get("message").asText()).contains("审核结论");
        verify(service, never()).review(anyLong(), anyBoolean());
    }

    @Test
    void getMailClassificationDetail_invalidId_returnsError() throws Exception {
        String json = tools.getMailClassificationDetail(0L);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isFalse();
        assertThat(node.get("message").asText()).contains("正整数");
        verify(service, never()).detail(any());
    }

    @Test
    void listUserMailboxes_returnsMailboxes() throws Exception {
        MailboxBriefVO box = new MailboxBriefVO();
        box.setMailboxId(1L);
        box.setEmail("user@example.com");
        box.setIsDefault(1);
        box.setImapConfigured(true);
        box.setSyncStatus("SUCCESS");
        box.setMessageCount(5L);
        when(service.mailboxes()).thenReturn(List.of(box));

        String json = tools.listUserMailboxes();

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isTrue();
        assertThat(node.get("data").get("count").asInt()).isEqualTo(1);
        JsonNode record = node.get("data").get("mailboxes").get(0);
        assertThat(record.get("mailboxId").asLong()).isEqualTo(1L);
        assertThat(record.get("email").asText()).isEqualTo("user@example.com");
        assertThat(record.get("messageCount").asLong()).isEqualTo(5L);
    }

    @Test
    void listMailboxMails_returnsRecordsWithClassifyStatus() throws Exception {
        SyncedMailBriefVO mail = new SyncedMailBriefVO();
        mail.setMailId(10L);
        mail.setSubject("应聘 Java");
        mail.setClassifyStatus("PENDING_REVIEW");
        when(service.syncedMails(1L, "简历", 1, 10))
                .thenReturn(new PageResult<>(1, 10, 1L, List.of(mail)));

        String json = tools.listMailboxMails(1L, "简历", 10);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isTrue();
        JsonNode record = node.get("data").get("records").get(0);
        assertThat(record.get("mailId").asLong()).isEqualTo(10L);
        assertThat(record.get("classifyStatus").asText()).isEqualTo("PENDING_REVIEW");
    }

    @Test
    void listMailboxMails_invalidMailboxId_returnsError() throws Exception {
        String json = tools.listMailboxMails(0L, null, 10);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isFalse();
        assertThat(node.get("message").asText()).contains("正整数");
        verifyNoInteractions(service);
    }

    @Test
    void classifyMail_returnsClassificationDetail() throws Exception {
        MailClassificationDetailVO detail = new MailClassificationDetailVO();
        detail.setId(11L);
        detail.setMailId(10L);
        detail.setStatus("AUTO_APPROVED");
        detail.setIsResume(1);
        detail.setConfidence(0.9D);
        detail.setReason("规则命中");
        detail.setBody("邮件正文");
        when(service.classifyAndDetail(10L)).thenReturn(detail);

        String json = tools.classifyMail(10L);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isTrue();
        assertThat(node.get("data").get("status").asText()).isEqualTo("AUTO_APPROVED");
        assertThat(node.get("data").get("isResume").asInt()).isEqualTo(1);
        assertThat(node.get("data").get("body").asText()).isEqualTo("邮件正文");
    }

    @Test
    void classifyMail_invalidId_returnsError() throws Exception {
        String json = tools.classifyMail(0L);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isFalse();
        assertThat(node.get("message").asText()).contains("正整数");
        verify(service, never()).classifyAndDetail(any());
    }
}
