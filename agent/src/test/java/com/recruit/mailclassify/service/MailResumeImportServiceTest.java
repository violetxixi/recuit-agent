package com.recruit.mailclassify.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.recruit.llm.service.AesEncryptor;
import com.recruit.mailbox.entity.UserMailbox;
import com.recruit.mailbox.mapper.UserMailboxMapper;
import com.recruit.mailbox.service.ImapMailClient;
import com.recruit.mailclassify.entity.MailClassification;
import com.recruit.mailclassify.mapper.MailClassificationMapper;
import com.recruit.mailsync.entity.MailMessage;
import com.recruit.mailsync.mapper.MailMessageMapper;
import com.recruit.resume.entity.Resume;
import com.recruit.resume.mapper.ResumeMapper;
import com.recruit.resume.service.ResumeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Collection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 邮件 → 简历导入链路单元测试。
 */
class MailResumeImportServiceTest {

    private static final Long USER_ID = 7L;
    private static final Long MAIL_ID = 10L;
    private static final Long MAILBOX_ID = 2L;
    private static final Long CLASSIFICATION_ID = 5L;

    private MailClassificationMapper classificationMapper;
    private MailMessageMapper messageMapper;
    private UserMailboxMapper mailboxMapper;
    private AesEncryptor encryptor;
    private ImapMailClient imapClient;
    private ResumeService resumeService;
    private ResumeMapper resumeMapper;
    private MailResumeImportService service;

    @BeforeEach
    void setUp() {
        classificationMapper = mock(MailClassificationMapper.class);
        messageMapper = mock(MailMessageMapper.class);
        mailboxMapper = mock(UserMailboxMapper.class);
        encryptor = mock(AesEncryptor.class);
        imapClient = mock(ImapMailClient.class);
        resumeService = mock(ResumeService.class);
        resumeMapper = mock(ResumeMapper.class);
        service = new MailResumeImportService(classificationMapper, messageMapper, mailboxMapper,
                encryptor, imapClient, resumeService, resumeMapper);
    }

    @Test
    void importForMail_noSupportedAttachment_skips() throws Exception {
        when(classificationMapper.selectOne(any(QueryWrapper.class))).thenReturn(classification(1));
        when(messageMapper.selectById(MAIL_ID)).thenReturn(mail("说明.txt, 附件.zip"));

        String status = service.importForMail(USER_ID, MAIL_ID);

        assertThat(status).isEqualTo(MailResumeImportService.STATUS_SKIPPED);
        verify(imapClient, never()).downloadAttachment(any(), anyLong(), anyString());
        assertUpdateContains(MailResumeImportService.STATUS_SKIPPED, "未找到可解析的简历附件");
    }

    @Test
    void importForMail_qrImageAttachment_skips() throws Exception {
        when(classificationMapper.selectOne(any(QueryWrapper.class))).thenReturn(classification(1));
        when(messageMapper.selectById(MAIL_ID)).thenReturn(mail("59-2-二维码_当前.png"));

        String status = service.importForMail(USER_ID, MAIL_ID);

        assertThat(status).isEqualTo(MailResumeImportService.STATUS_SKIPPED);
        verify(imapClient, never()).downloadAttachment(any(), anyLong(), anyString());
        assertUpdateContains(MailResumeImportService.STATUS_SKIPPED, "未找到可解析的简历附件");
    }

    @Test
    void importForMail_mailboxWithoutImap_fails() {
        when(classificationMapper.selectOne(any(QueryWrapper.class))).thenReturn(classification(1));
        when(messageMapper.selectById(MAIL_ID)).thenReturn(mail("张三-简历.pdf"));
        when(mailboxMapper.selectById(MAILBOX_ID)).thenReturn(new UserMailbox());

        String status = service.importForMail(USER_ID, MAIL_ID);

        assertThat(status).isEqualTo(MailResumeImportService.STATUS_FAILED);
        assertUpdateContains(MailResumeImportService.STATUS_FAILED, "未配置 IMAP");
    }

    @Test
    void importForMail_attachmentMissingInImap_skips() throws Exception {
        when(classificationMapper.selectOne(any(QueryWrapper.class))).thenReturn(classification(1));
        when(messageMapper.selectById(MAIL_ID)).thenReturn(mail("张三-简历.pdf"));
        when(mailboxMapper.selectById(MAILBOX_ID)).thenReturn(mailbox());
        when(encryptor.decrypt("CIPHER")).thenReturn("password");
        when(imapClient.downloadAttachment(any(), eq(253L), eq("张三-简历.pdf"))).thenReturn(null);

        String status = service.importForMail(USER_ID, MAIL_ID);

        assertThat(status).isEqualTo(MailResumeImportService.STATUS_SKIPPED);
        assertUpdateContains(MailResumeImportService.STATUS_SKIPPED, "IMAP 中未找到附件");
    }

    @Test
    void importForMail_smallImage_skips() throws Exception {
        when(classificationMapper.selectOne(any(QueryWrapper.class))).thenReturn(classification(1));
        when(messageMapper.selectById(MAIL_ID)).thenReturn(mail("简历截图.png"));
        when(mailboxMapper.selectById(MAILBOX_ID)).thenReturn(mailbox());
        when(imapClient.downloadAttachment(any(), anyLong(), anyString())).thenReturn(new byte[1024]);

        String status = service.importForMail(USER_ID, MAIL_ID);

        assertThat(status).isEqualTo(MailResumeImportService.STATUS_SKIPPED);
        assertUpdateContains(MailResumeImportService.STATUS_SKIPPED, "图片附件过小");
    }

    @Test
    void importForMail_success_createsResumeAndMarksImported() throws Exception {
        when(classificationMapper.selectOne(any(QueryWrapper.class))).thenReturn(classification(1));
        when(messageMapper.selectById(MAIL_ID)).thenReturn(mail("张三-简历.pdf"));
        when(mailboxMapper.selectById(MAILBOX_ID)).thenReturn(mailbox());
        when(imapClient.downloadAttachment(any(), eq(253L), eq("张三-简历.pdf")))
                .thenReturn("pdf-bytes".getBytes());
        Resume created = new Resume();
        created.setId(99L);
        when(resumeService.importFromEmail(eq(USER_ID), eq("张三-简历.pdf"), any(), eq(MAIL_ID)))
                .thenReturn(created);

        String status = service.importForMail(USER_ID, MAIL_ID);

        assertThat(status).isEqualTo(MailResumeImportService.STATUS_IMPORTED);
        verify(resumeService).importFromEmail(eq(USER_ID), eq("张三-简历.pdf"), any(), eq(MAIL_ID));
        assertUpdateContains(MailResumeImportService.STATUS_IMPORTED, null);
        assertUpdateParamsContain(99L);
    }

    @Test
    void importForMail_resumeAlreadyExists_isIdempotent() throws Exception {
        when(classificationMapper.selectOne(any(QueryWrapper.class))).thenReturn(classification(1));
        when(messageMapper.selectById(MAIL_ID)).thenReturn(mail("张三-简历.pdf"));
        Resume existing = new Resume();
        existing.setId(88L);
        when(resumeMapper.selectOne(any(QueryWrapper.class))).thenReturn(existing);

        String status = service.importForMail(USER_ID, MAIL_ID);

        assertThat(status).isEqualTo(MailResumeImportService.STATUS_IMPORTED);
        verify(imapClient, never()).downloadAttachment(any(), anyLong(), anyString());
        verify(resumeService, never()).importFromEmail(any(), any(), any(), any());
        assertUpdateParamsContain(88L);
    }

    @Test
    void importForMail_notResume_returnsNull() {
        when(classificationMapper.selectOne(any(QueryWrapper.class))).thenReturn(classification(0));

        assertThat(service.importForMail(USER_ID, MAIL_ID)).isNull();
        verify(classificationMapper, never()).update(any(), any());
    }

    // ==================== 辅助 ====================

    private void assertUpdateContains(String expectedStatus, String expectedErrorPart) {
        ArgumentCaptor<Wrapper<MailClassification>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(classificationMapper).update(any(), captor.capture());
        UpdateWrapper<?> wrapper = (UpdateWrapper<?>) captor.getValue();
        assertThat(wrapper.getSqlSet()).contains("import_status");
        Collection<Object> params = wrapper.getParamNameValuePairs().values();
        assertThat(params).contains(expectedStatus);
        if (expectedErrorPart != null) {
            assertThat(params.toString()).contains(expectedErrorPart);
        }
    }

    private void assertUpdateParamsContain(Long resumeId) {
        ArgumentCaptor<Wrapper<MailClassification>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(classificationMapper).update(any(), captor.capture());
        assertThat(((UpdateWrapper<?>) captor.getValue()).getParamNameValuePairs().values()).contains(resumeId);
    }

    private MailClassification classification(int isResume) {
        MailClassification entity = new MailClassification();
        entity.setId(CLASSIFICATION_ID);
        entity.setMailId(MAIL_ID);
        entity.setMailboxId(MAILBOX_ID);
        entity.setUserId(USER_ID);
        entity.setIsResume(isResume);
        entity.setStatus(MailClassifyService.STATUS_AUTO_APPROVED);
        entity.setImportStatus(MailResumeImportService.STATUS_NOT_IMPORTED);
        return entity;
    }

    private MailMessage mail(String attachmentNames) {
        MailMessage mail = new MailMessage();
        mail.setId(MAIL_ID);
        mail.setUserId(USER_ID);
        mail.setMailboxId(MAILBOX_ID);
        mail.setUid(253L);
        mail.setSubject("应聘 Java");
        mail.setAttachmentNames(attachmentNames);
        return mail;
    }

    private UserMailbox mailbox() {
        UserMailbox box = new UserMailbox();
        box.setId(MAILBOX_ID);
        box.setUserId(USER_ID);
        box.setEmail("user@example.com");
        box.setImapHost("imap.example.com");
        box.setImapPort(993);
        box.setImapSsl(1);
        box.setImapUsername("user@example.com");
        box.setImapPasswordCipher("CIPHER");
        return box;
    }
}
