package com.recruit.mailsync.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.auth.CurrentUser;
import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.PageResult;
import com.recruit.llm.service.AesEncryptor;
import com.recruit.mailbox.entity.UserMailbox;
import com.recruit.mailbox.mapper.UserMailboxMapper;
import com.recruit.mailbox.service.ImapMailClient;
import com.recruit.mailsync.dto.MailMessageDetailVO;
import com.recruit.mailsync.dto.SyncResult;
import com.recruit.mailsync.entity.MailMessage;
import com.recruit.mailsync.mapper.MailMessageMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * MailSyncService 单元测试：增量起点、UIDVALIDITY 变化触发全量、幂等写入、
 * 越权访问 403、正文加解密、按邮箱隔离查询。纯 Mockito，不连库不连 IMAP。
 */
@ExtendWith(MockitoExtension.class)
class MailSyncServiceTest {

    private static final Long USER_ID = 7L;
    private static final Long MAILBOX_ID = 1L;

    @Mock private UserMailboxMapper mailboxMapper;
    @Mock private MailMessageMapper messageMapper;
    @Mock private AesEncryptor encryptor;
    @Mock private ImapMailClient imapClient;
    @Mock private ApplicationEventPublisher eventPublisher;

    @InjectMocks private MailSyncService service;

    @BeforeEach
    void setUp() {
        CurrentUser me = new CurrentUser(USER_ID, "tester", "USER");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(me, null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    // ==================== 增量同步 ====================

    @Test
    void sync_incremental_startsFromLastUidPlusOne_andEncryptsBody() throws Exception {
        UserMailbox box = configuredBox(MAILBOX_ID, USER_ID);
        box.setUidValidity(100L);
        box.setLastUid(5L);

        when(mailboxMapper.selectById(MAILBOX_ID)).thenReturn(box);
        when(encryptor.decrypt("pwd-cipher")).thenReturn("pwd");
        when(imapClient.uidValidity(any(ImapMailClient.MailConfig.class))).thenReturn(100L);
        when(imapClient.fetchSince(any(ImapMailClient.MailConfig.class), eq(6L), eq(200)))
                .thenReturn(List.of(mail(6L, "hello body")));
        when(messageMapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        when(encryptor.encrypt("hello body")).thenReturn("ENCRYPTED");
        when(messageMapper.insert(any(MailMessage.class))).thenReturn(1);

        SyncResult result = service.sync(MAILBOX_ID, false);

        assertThat(result.getMode()).isEqualTo("INCREMENTAL");
        assertThat(result.getFetched()).isEqualTo(1);
        assertThat(result.getLastUid()).isEqualTo(6L);
        // 增量模式不允许清空本地副本
        verify(messageMapper, never()).delete(any(QueryWrapper.class));

        ArgumentCaptor<MailMessage> captor = ArgumentCaptor.forClass(MailMessage.class);
        verify(messageMapper).insert(captor.capture());
        MailMessage saved = captor.getValue();
        assertThat(saved.getBodyCipher()).isEqualTo("ENCRYPTED");
        assertThat(saved.getUserId()).isEqualTo(USER_ID);
        assertThat(saved.getMailboxId()).isEqualTo(MAILBOX_ID);
        assertThat(saved.getUid()).isEqualTo(6L);
        assertThat(saved.getFolder()).isEqualTo("INBOX");
    }

    @Test
    void sync_uidValidityChanged_triggersFullRescanFromOne() throws Exception {
        UserMailbox box = configuredBox(MAILBOX_ID, USER_ID);
        box.setUidValidity(100L);
        box.setLastUid(5L);

        when(mailboxMapper.selectById(MAILBOX_ID)).thenReturn(box);
        when(encryptor.decrypt("pwd-cipher")).thenReturn("pwd");
        // 服务端 UIDVALIDITY 变为 200，历史 UID 失效
        when(imapClient.uidValidity(any(ImapMailClient.MailConfig.class))).thenReturn(200L);
        when(imapClient.fetchSince(any(ImapMailClient.MailConfig.class), eq(1L), eq(200)))
                .thenReturn(List.of());

        SyncResult result = service.sync(MAILBOX_ID, false);

        assertThat(result.getMode()).isEqualTo("FULL");
        assertThat(result.getFetched()).isZero();
        // 必须先清空本地副本，再从 UID 1 重扫
        verify(messageMapper).delete(any(QueryWrapper.class));
        verify(imapClient).fetchSince(any(ImapMailClient.MailConfig.class), eq(1L), eq(200));
    }

    @Test
    void sync_manualFull_alwaysResets() throws Exception {
        UserMailbox box = configuredBox(MAILBOX_ID, USER_ID);
        box.setUidValidity(100L);
        box.setLastUid(50L);

        when(mailboxMapper.selectById(MAILBOX_ID)).thenReturn(box);
        when(encryptor.decrypt("pwd-cipher")).thenReturn("pwd");
        when(imapClient.uidValidity(any(ImapMailClient.MailConfig.class))).thenReturn(100L);
        when(imapClient.fetchSince(any(ImapMailClient.MailConfig.class), eq(1L), eq(200)))
                .thenReturn(List.of());

        SyncResult result = service.sync(MAILBOX_ID, true);

        assertThat(result.getMode()).isEqualTo("FULL");
        verify(messageMapper).delete(any(QueryWrapper.class));
        verify(imapClient).fetchSince(any(ImapMailClient.MailConfig.class), eq(1L), eq(200));
    }

    // ==================== 幂等 ====================

    @Test
    void sync_duplicateUid_updatesInsteadOfInsert() throws Exception {
        UserMailbox box = configuredBox(MAILBOX_ID, USER_ID);
        box.setUidValidity(100L);
        box.setLastUid(5L);

        MailMessage existing = new MailMessage();
        existing.setId(99L);
        existing.setUserId(USER_ID);
        existing.setMailboxId(MAILBOX_ID);
        existing.setUid(6L);

        when(mailboxMapper.selectById(MAILBOX_ID)).thenReturn(box);
        when(encryptor.decrypt("pwd-cipher")).thenReturn("pwd");
        when(imapClient.uidValidity(any(ImapMailClient.MailConfig.class))).thenReturn(100L);
        when(imapClient.fetchSince(any(ImapMailClient.MailConfig.class), eq(6L), eq(200)))
                .thenReturn(List.of(mail(6L, "body")));
        when(messageMapper.selectOne(any(QueryWrapper.class))).thenReturn(existing);
        when(encryptor.encrypt("body")).thenReturn("ENC");

        service.sync(MAILBOX_ID, false);

        // 同一 UID 已存在：更新而不是重复插入（唯一索引不会报错）
        verify(messageMapper, never()).insert(any(MailMessage.class));
        verify(messageMapper).update(isNull(), any(UpdateWrapper.class));
    }

    // ==================== 权限隔离 ====================

    @Test
    void sync_otherUsersMailbox_returns403_andNeverTouchesImap() throws Exception {
        UserMailbox others = configuredBox(MAILBOX_ID, 999L);
        when(mailboxMapper.selectById(MAILBOX_ID)).thenReturn(others);

        assertThatThrownBy(() -> service.sync(MAILBOX_ID, false))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
        verify(imapClient, never()).uidValidity(any());
    }

    @Test
    void messages_otherUsersMailbox_returns403() {
        when(mailboxMapper.selectById(MAILBOX_ID)).thenReturn(configuredBox(MAILBOX_ID, 999L));

        assertThatThrownBy(() -> service.messages(MAILBOX_ID, null, 1, 20))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
        verify(messageMapper, never()).selectPage(any(Page.class), any(QueryWrapper.class));
    }

    @Test
    void detail_otherUsersMessage_returns403() {
        MailMessage message = new MailMessage();
        message.setId(5L);
        message.setUserId(999L);
        message.setBodyCipher("CIPHER");
        when(messageMapper.selectById(5L)).thenReturn(message);

        assertThatThrownBy(() -> service.detail(5L))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
        verify(encryptor, never()).decrypt(anyString());
    }

    // ==================== 查询隔离与正文解密 ====================

    @Test
    void messages_filtersByUserAndMailbox() {
        when(mailboxMapper.selectById(MAILBOX_ID)).thenReturn(configuredBox(MAILBOX_ID, USER_ID));
        Page<MailMessage> emptyPage = new Page<>(1, 20);
        emptyPage.setRecords(List.of());
        when(messageMapper.selectPage(any(Page.class), any(QueryWrapper.class))).thenReturn(emptyPage);

        PageResult<?> result = service.messages(MAILBOX_ID, "面试", 1, 20);

        assertThat(result.getTotal()).isZero();
        ArgumentCaptor<QueryWrapper> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(messageMapper).selectPage(any(Page.class), captor.capture());
        String sql = captor.getValue().getSqlSegment();
        // 多邮箱分类：必须同时带 user_id 与 mailbox_id，避免串邮箱、越权
        assertThat(sql).contains("user_id").contains("mailbox_id");
    }

    @Test
    void detail_decryptsBodyAndMarksRead() {
        MailMessage message = new MailMessage();
        message.setId(5L);
        message.setUserId(USER_ID);
        message.setMailboxId(MAILBOX_ID);
        message.setBodyCipher("CIPHER");
        message.setIsRead(0);
        message.setSubject("面试邀约");

        when(messageMapper.selectById(5L)).thenReturn(message);
        when(encryptor.decrypt("CIPHER")).thenReturn("正文内容");
        when(mailboxMapper.selectById(MAILBOX_ID)).thenReturn(configuredBox(MAILBOX_ID, USER_ID));

        MailMessageDetailVO vo = service.detail(5L);

        assertThat(vo.getBody()).isEqualTo("正文内容");
        assertThat(vo.getIsRead()).isEqualTo(1);
        assertThat(vo.getMailboxEmail()).isEqualTo("user@example.com");
        verify(messageMapper).update(isNull(), any(UpdateWrapper.class));
    }

    // ==================== 测试辅助 ====================

    /** 构造一个已完整配置 IMAP 的邮箱 */
    private UserMailbox configuredBox(Long id, Long userId) {
        UserMailbox box = new UserMailbox();
        box.setId(id);
        box.setUserId(userId);
        box.setEmail("user@example.com");
        box.setVerified(1);
        box.setImapHost("imap.example.com");
        box.setImapPort(993);
        box.setImapSsl(1);
        box.setImapUsername("user@example.com");
        box.setImapPasswordCipher("pwd-cipher");
        return box;
    }

    private ImapMailClient.SyncedMail mail(long uid, String body) {
        return new ImapMailClient.SyncedMail(uid, "主题" + uid, "张三", "zhangsan@example.com",
                "user@example.com", LocalDateTime.now(), "摘要" + uid, body,
                false, "", 1024, false);
    }
}
