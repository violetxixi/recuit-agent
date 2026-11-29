package com.recruit.mailbox.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.recruit.auth.CurrentUser;
import com.recruit.llm.service.AesEncryptor;
import com.recruit.mailbox.entity.UserMailbox;
import com.recruit.mailbox.mapper.UserMailboxMapper;
import com.recruit.mailbox.service.ImapMailClient;
import jakarta.mail.MessagingException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * MailboxTools 单元测试：结构化 JSON 返回、未绑定/未配置/IMAP 异常处理、已读标记。
 * IMAP 网络层全部 mock，不依赖真实邮箱。
 */
@ExtendWith(MockitoExtension.class)
class MailboxToolsTest {

    private static final Long USER_ID = 7L;

    @Mock private UserMailboxMapper mailboxMapper;
    @Mock private AesEncryptor encryptor;
    @Mock private ImapMailClient imapClient;

    private MailboxTools tools;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        tools = new MailboxTools(mailboxMapper, encryptor, imapClient, objectMapper, code -> true, null, null);
        CurrentUser me = new CurrentUser(USER_ID, "tester", "USER");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(me, null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listMails_notLoggedIn_returnsStructuredError() throws Exception {
        SecurityContextHolder.clearContext();

        JsonNode body = read(tools.listMails(10, 0));

        assertThat(body.get("success").asBoolean()).isFalse();
        assertThat(body.get("message").asText()).contains("未登录");
    }

    @Test
    void listMails_notBound_returnsStructuredError() throws Exception {
        when(mailboxMapper.selectOne(any(QueryWrapper.class))).thenReturn(null);

        JsonNode body = read(tools.listMails(10, 0));

        assertThat(body.get("success").asBoolean()).isFalse();
        assertThat(body.get("message").asText()).contains("尚未绑定邮箱");
    }

    @Test
    void listMails_success_returnsStructuredMails() throws Exception {
        when(mailboxMapper.selectOne(any(QueryWrapper.class))).thenReturn(boundMailbox());
        when(encryptor.decrypt("CIPHER")).thenReturn("secret");
        ImapMailClient.MailSummary summary = new ImapMailClient.MailSummary(
                1, "面试通知", "HR <hr@example.com>", "hr@example.com", "2026-11-27 10:00:00", false, 1024);
        when(imapClient.list(any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(List.of(summary));

        JsonNode body = read(tools.listMails(null, null));

        assertThat(body.get("success").asBoolean()).isTrue();
        assertThat(body.get("data").get("count").asInt()).isEqualTo(1);
        assertThat(body.get("data").get("mails").get(0).get("subject").asText()).isEqualTo("面试通知");
        verify(imapClient).list(any(), any(), any(), any(), any(), eq(10), eq(0));
    }

    @Test
    void listMails_imapFailure_returnsStructuredError() throws Exception {
        when(mailboxMapper.selectOne(any(QueryWrapper.class))).thenReturn(boundMailbox());
        when(encryptor.decrypt("CIPHER")).thenReturn("secret");
        when(imapClient.list(any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenThrow(new MessagingException("connection refused"));

        JsonNode body = read(tools.listMails(5, 0));

        assertThat(body.get("success").asBoolean()).isFalse();
        assertThat(body.get("message").asText()).contains("IMAP 操作失败");
    }

    @Test
    void searchMails_invalidDate_returnsStructuredError() throws Exception {
        JsonNode body = read(tools.searchMails("面试", null, "2026/01/01", null, 5));

        assertThat(body.get("success").asBoolean()).isFalse();
        assertThat(body.get("message").asText()).contains("yyyy-MM-dd");
    }

    @Test
    void getMailDetail_invalidNumber_returnsStructuredError() throws Exception {
        JsonNode body = read(tools.getMailDetail(0));

        assertThat(body.get("success").asBoolean()).isFalse();
        assertThat(body.get("message").asText()).contains("邮件序号");
    }

    @Test
    void markMailRead_success_marksSeen() throws Exception {
        when(mailboxMapper.selectOne(any(QueryWrapper.class))).thenReturn(boundMailbox());
        when(encryptor.decrypt("CIPHER")).thenReturn("secret");

        JsonNode body = read(tools.markMailRead(3));

        assertThat(body.get("success").asBoolean()).isTrue();
        assertThat(body.get("data").get("messageNumber").asInt()).isEqualTo(3);
        assertThat(body.get("data").get("seen").asBoolean()).isTrue();
        verify(imapClient).markSeen(any(ImapMailClient.MailConfig.class), eq(3), eq(true));
    }

    @Test
    void markMailUnread_success_marksUnseen() throws Exception {
        when(mailboxMapper.selectOne(any(QueryWrapper.class))).thenReturn(boundMailbox());
        when(encryptor.decrypt("CIPHER")).thenReturn("secret");

        JsonNode body = read(tools.markMailUnread(4));

        assertThat(body.get("success").asBoolean()).isTrue();
        verify(imapClient).markSeen(any(ImapMailClient.MailConfig.class), eq(4), eq(false));
    }

    private JsonNode read(String json) throws Exception {
        return objectMapper.readTree(json);
    }

    private UserMailbox boundMailbox() {
        UserMailbox box = new UserMailbox();
        box.setUserId(USER_ID);
        box.setEmail("me@example.com");
        box.setVerified(1);
        box.setImapHost("imap.example.com");
        box.setImapPort(993);
        box.setImapSsl(1);
        box.setImapPasswordCipher("CIPHER");
        return box;
    }
}
