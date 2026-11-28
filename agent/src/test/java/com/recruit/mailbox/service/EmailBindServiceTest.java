package com.recruit.mailbox.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.recruit.auth.CurrentUser;
import com.recruit.common.BusinessException;
import com.recruit.llm.service.AesEncryptor;
import com.recruit.mailbox.dto.ImapConfigRequest;
import com.recruit.mailbox.dto.ImapTestResult;
import com.recruit.mailbox.dto.MailboxInfoResponse;
import com.recruit.mailbox.dto.SendCodeResponse;
import com.recruit.mailbox.entity.UserMailbox;
import com.recruit.mailbox.mapper.UserMailboxMapper;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * EmailBindService 单元测试（多邮箱）：验证码用途隔离、绑定上限、全局唯一、
 * 默认邮箱切换与解绑后自动提升、IMAP 配置加密脱敏、连接测试失败返回。
 */
@ExtendWith(MockitoExtension.class)
class EmailBindServiceTest {

    private static final Long USER_ID = 7L;

    @Mock private UserMailboxMapper mapper;
    @Mock private EmailCodeService codeService;
    @Mock private MailSendService mailSendService;
    @Mock private AesEncryptor encryptor;
    @Mock private ImapMailClient imapClient;

    @InjectMocks private EmailBindService service;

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

    // ==================== 查询 ====================

    @Test
    void getCurrent_notBound_returnsNull() {
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        assertThat(service.getCurrent()).isNull();
    }

    @Test
    void listAll_returnsAllMailboxes() {
        when(mapper.selectList(any(QueryWrapper.class))).thenReturn(List.of(
                mailbox(USER_ID, "default@example.com", 1),
                mailbox(USER_ID, "second@example.com", 0)));

        List<MailboxInfoResponse> list = service.listAll();

        assertThat(list).hasSize(2);
        assertThat(list.get(0).getIsDefault()).isEqualTo(1);
        assertThat(list.get(0).getEmail()).isEqualTo("default@example.com");
    }

    // ==================== 验证码 ====================

    @Test
    void sendCode_bind_smtpNotConfigured_returnsDevCode() {
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        when(codeService.generateAndStore(USER_ID, "test@example.com", EmailCodeService.PURPOSE_BIND))
                .thenReturn("123456");
        when(mailSendService.isConfigured()).thenReturn(false);

        SendCodeResponse response = service.sendCode("Test@Example.com", null);

        assertThat(response.isSent()).isFalse();
        assertThat(response.getDevCode()).isEqualTo("123456");
        assertThat(response.getMessage()).contains("开发模式");
    }

    @Test
    void sendCode_bind_smtpConfigured_sendsMail() throws Exception {
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        when(codeService.generateAndStore(USER_ID, "test@example.com", EmailCodeService.PURPOSE_BIND))
                .thenReturn("654321");
        when(mailSendService.isConfigured()).thenReturn(true);

        SendCodeResponse response = service.sendCode("test@example.com", "BIND");

        assertThat(response.isSent()).isTrue();
        verify(mailSendService).sendVerificationCode("test@example.com", "654321", "绑定");
    }

    @Test
    void sendCode_sendFailure_releasesLimit() throws Exception {
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        when(codeService.generateAndStore(USER_ID, "test@example.com", EmailCodeService.PURPOSE_BIND))
                .thenReturn("111111");
        when(mailSendService.isConfigured()).thenReturn(true);
        doThrow(new MessagingException("smtp down"))
                .when(mailSendService).sendVerificationCode(anyString(), anyString(), anyString());

        assertThatThrownBy(() -> service.sendCode("test@example.com", null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("发送失败");
        verify(codeService).releaseSendLimit(USER_ID, EmailCodeService.PURPOSE_BIND);
        verify(codeService).clearCode(USER_ID, EmailCodeService.PURPOSE_BIND);
    }

    @Test
    void sendCode_boundByOthers_rejects() {
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(mailbox(8L, "test@example.com", 0));

        assertThatThrownBy(() -> service.sendCode("test@example.com", "BIND"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已被其他账号绑定");
        verify(codeService, never()).generateAndStore(any(), anyString(), anyString());
    }

    @Test
    void sendCode_limitReached_rejects() {
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(5L);
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);

        assertThatThrownBy(() -> service.sendCode("sixth@example.com", "BIND"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("最多绑定 5 个邮箱");
    }

    @Test
    void sendCode_unbindPurpose_notOwned_rejects() {
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);

        assertThatThrownBy(() -> service.sendCode("other@example.com", "UNBIND"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("未绑定到当前账号");
    }

    @Test
    void sendCode_unverifiedMailbox_rejects() {
        UserMailbox unverified = mailbox(USER_ID, "unverified@example.com", 0);
        unverified.setVerified(0);
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(unverified);

        assertThatThrownBy(() -> service.sendCode("unverified@example.com", "DEFAULT"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("尚未完成验证");
    }

    @Test
    void sendCode_invalidPurpose_rejects() {
        assertThatThrownBy(() -> service.sendCode("a@b.com", "HACK"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("非法的验证码用途");
    }

    // ==================== 绑定 ====================

    @Test
    void bind_firstMailbox_becomesDefault() {
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        when(codeService.verifyAndConsume(USER_ID, "new@example.com", "123456",
                EmailCodeService.PURPOSE_BIND)).thenReturn(true);
        when(mapper.insert(any(UserMailbox.class))).thenAnswer(inv -> {
            UserMailbox box = inv.getArgument(0);
            box.setId(100L);
            return 1;
        });

        MailboxInfoResponse response = service.bind("NEW@example.com", "123456");

        assertThat(response.getEmail()).isEqualTo("new@example.com");
        assertThat(response.getVerified()).isEqualTo(1);
        // 首个邮箱自动成为默认邮箱，保证存量用户升级后 Agent 功能可用
        assertThat(response.getIsDefault()).isEqualTo(1);
    }

    @Test
    void bind_secondMailbox_notDefault() {
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(1L);
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        when(codeService.verifyAndConsume(USER_ID, "second@example.com", "123456",
                EmailCodeService.PURPOSE_BIND)).thenReturn(true);
        when(mapper.insert(any(UserMailbox.class))).thenAnswer(inv -> {
            UserMailbox box = inv.getArgument(0);
            box.setId(101L);
            return 1;
        });

        MailboxInfoResponse response = service.bind("second@example.com", "123456");

        assertThat(response.getIsDefault()).isEqualTo(0);
    }

    @Test
    void bind_limitReached_rejectsBeforeConsumingCode() {
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(5L);

        assertThatThrownBy(() -> service.bind("sixth@example.com", "123456"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("最多绑定 5 个邮箱");
        verify(codeService, never()).verifyAndConsume(any(), anyString(), anyString(), anyString());
        verify(mapper, never()).insert(any(UserMailbox.class));
    }

    @Test
    void bind_duplicateOwnMailbox_rejects() {
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(1L);
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(mailbox(USER_ID, "same@example.com", 1));

        assertThatThrownBy(() -> service.bind("same@example.com", "123456"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已绑定到当前账号");
        verify(mapper, never()).insert(any(UserMailbox.class));
    }

    @Test
    void bind_wrongCode_rejects() {
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(1L);
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        when(codeService.verifyAndConsume(USER_ID, "new@example.com", "000000",
                EmailCodeService.PURPOSE_BIND)).thenReturn(false);

        assertThatThrownBy(() -> service.bind("new@example.com", "000000"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("验证码错误");
        verify(mapper, never()).insert(any(UserMailbox.class));
    }

    // ==================== 解绑 / 设为默认 ====================

    @Test
    void unbind_nonDefault_deletesRow() {
        UserMailbox box = mailbox(USER_ID, "second@example.com", 0);
        box.setId(9L);
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(box);
        when(codeService.verifyAndConsume(USER_ID, "second@example.com", "123456",
                EmailCodeService.PURPOSE_UNBIND)).thenReturn(true);

        service.unbind("second@example.com", "123456");

        verify(mapper).deleteById(9L);
        // 非默认邮箱解绑后不需要提升默认
        verify(mapper, never()).update(any(), any(UpdateWrapper.class));
    }

    @Test
    void unbind_default_promotesEarliestRemaining() {
        UserMailbox def = mailbox(USER_ID, "default@example.com", 1);
        def.setId(9L);
        UserMailbox remaining = mailbox(USER_ID, "second@example.com", 0);
        remaining.setId(10L);
        // 第一次查目标邮箱，第二次查剩余最早邮箱
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(def, remaining);
        when(codeService.verifyAndConsume(USER_ID, "default@example.com", "123456",
                EmailCodeService.PURPOSE_UNBIND)).thenReturn(true);

        service.unbind("default@example.com", "123456");

        verify(mapper).deleteById(9L);
        // 解绑后自动把最早剩余邮箱设为默认（不设硬限制，避免 Agent 功能无故不可用）
        verify(mapper).update(any(), any(UpdateWrapper.class));
    }

    @Test
    void unbind_noRemaining_skipsPromotion() {
        UserMailbox def = mailbox(USER_ID, "only@example.com", 1);
        def.setId(11L);
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(def, (UserMailbox) null);
        when(codeService.verifyAndConsume(USER_ID, "only@example.com", "123456",
                EmailCodeService.PURPOSE_UNBIND)).thenReturn(true);

        service.unbind("only@example.com", "123456");

        verify(mapper).deleteById(11L);
        verify(mapper, never()).update(any(), any(UpdateWrapper.class));
    }

    @Test
    void unbind_wrongCode_keepsBinding() {
        UserMailbox box = mailbox(USER_ID, "second@example.com", 0);
        box.setId(12L);
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(box);
        when(codeService.verifyAndConsume(USER_ID, "second@example.com", "000000",
                EmailCodeService.PURPOSE_UNBIND)).thenReturn(false);

        assertThatThrownBy(() -> service.unbind("second@example.com", "000000"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("验证码错误");
        verify(mapper, never()).deleteById(anyLong());
    }

    @Test
    void setDefault_clearsOthersThenMarksTarget() {
        UserMailbox box = mailbox(USER_ID, "second@example.com", 0);
        box.setId(20L);
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(box);
        when(codeService.verifyAndConsume(USER_ID, "second@example.com", "123456",
                EmailCodeService.PURPOSE_DEFAULT)).thenReturn(true);

        MailboxInfoResponse response = service.setDefault("second@example.com", "123456");

        assertThat(response.getIsDefault()).isEqualTo(1);
        // 先全部置 0，再置目标为 1，保证"最多一个默认邮箱"
        verify(mapper, times(2)).update(any(), any(UpdateWrapper.class));
    }

    @Test
    void setDefault_emailNotOwned_rejects() {
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);

        assertThatThrownBy(() -> service.setDefault("other@example.com", "123456"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("未绑定到当前账号");
    }

    // ==================== IMAP ====================

    @Test
    void saveImapConfig_encryptsPasswordAndMasks() {
        UserMailbox existing = mailbox(USER_ID, "me@example.com", 1);
        existing.setId(3L);
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(existing);
        when(encryptor.encrypt("secret")).thenReturn("CIPHER");

        ImapConfigRequest req = new ImapConfigRequest();
        req.setImapHost("imap.example.com");
        req.setImapPort(993);
        req.setImapSsl(true);
        req.setImapPassword("secret");

        MailboxInfoResponse response = service.saveImapConfig(req);

        assertThat(existing.getImapPasswordCipher()).isEqualTo("CIPHER");
        assertThat(existing.getImapUsername()).isEqualTo("me@example.com");
        assertThat(response.getImapPassword()).isEqualTo("****");
    }

    @Test
    void saveImapConfig_maskedPassword_keepsOriginalCipher() {
        UserMailbox existing = mailbox(USER_ID, "me@example.com", 1);
        existing.setId(3L);
        existing.setImapPasswordCipher("OLD_CIPHER");
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(existing);

        ImapConfigRequest req = new ImapConfigRequest();
        req.setImapHost("imap.example.com");
        req.setImapPort(993);
        req.setImapPassword("****");

        service.saveImapConfig(req);

        assertThat(existing.getImapPasswordCipher()).isEqualTo("OLD_CIPHER");
        verify(encryptor, never()).encrypt(anyString());
    }

    @Test
    void saveImapConfig_notBound_rejects() {
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        ImapConfigRequest req = new ImapConfigRequest();
        req.setImapHost("imap.example.com");

        assertThatThrownBy(() -> service.saveImapConfig(req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("请先绑定邮箱");
    }

    @Test
    void testImap_authFailure_returnsBusinessFailure() throws Exception {
        UserMailbox existing = mailbox(USER_ID, "me@example.com", 1);
        existing.setImapPasswordCipher("CIPHER");
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(existing);
        when(encryptor.decrypt("CIPHER")).thenReturn("secret");
        doThrow(new AuthenticationFailedException("bad credentials"))
                .when(imapClient).testConnection(any(ImapMailClient.MailConfig.class));

        ImapConfigRequest req = new ImapConfigRequest();
        req.setImapHost("imap.example.com");
        req.setImapPort(993);
        req.setImapUsername("me@example.com");

        ImapTestResult result = service.testImap(req);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getMessage()).contains("认证失败");
        verify(imapClient, times(1)).testConnection(any(ImapMailClient.MailConfig.class));
    }

    private UserMailbox mailbox(Long userId, String email, int isDefault) {
        UserMailbox box = new UserMailbox();
        box.setUserId(userId);
        box.setEmail(email);
        box.setVerified(1);
        box.setIsDefault(isDefault);
        box.setImapSsl(1);
        return box;
    }
}
