package com.recruit.mailclassify.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.recruit.auth.CurrentUser;
import com.recruit.common.BusinessException;
import com.recruit.llm.entity.LlmModelConfig;
import com.recruit.llm.service.AesEncryptor;
import com.recruit.llm.service.ChatModelFactory;
import com.recruit.llm.service.LlmModelService;
import com.recruit.mailbox.entity.UserMailbox;
import com.recruit.mailbox.mapper.UserMailboxMapper;
import com.recruit.mailclassify.config.MailClassifyProperties;
import com.recruit.mailclassify.dto.ClassifyStatsVO;
import com.recruit.mailclassify.dto.MailClassificationDetailVO;
import com.recruit.mailclassify.entity.MailClassification;
import com.recruit.mailclassify.entity.MailClassificationLabel;
import com.recruit.mailclassify.mapper.MailClassificationLabelMapper;
import com.recruit.mailclassify.mapper.MailClassificationMapper;
import com.recruit.mailsync.entity.MailMessage;
import com.recruit.mailsync.mapper.MailMessageMapper;
import dev.langchain4j.model.chat.ChatModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * MailClassifyService 单元测试：规则直判、LLM 低置信转人工、非法 JSON 兜底、
 * 幂等跳过、人工审核落库与标注回流、越权 403、统计准确率。纯 Mockito，不连库不调模型。
 */
@ExtendWith(MockitoExtension.class)
class MailClassifyServiceTest {

    private static final Long USER_ID = 7L;
    private static final Long MAILBOX_ID = 1L;
    private static final Long MAIL_ID = 10L;

    @Mock private MailClassificationMapper classificationMapper;
    @Mock private MailClassificationLabelMapper labelMapper;
    @Mock private MailMessageMapper messageMapper;
    @Mock private UserMailboxMapper mailboxMapper;
    @Mock private AesEncryptor encryptor;
    @Mock private LlmModelService llmModelService;
    @Mock private ChatModelFactory modelFactory;

    private MailClassifyService service;

    @BeforeEach
    void setUp() {
        MailClassifyProperties properties = new MailClassifyProperties();
        service = new MailClassifyService(classificationMapper, labelMapper, messageMapper, mailboxMapper,
                encryptor, llmModelService, modelFactory, new ResumeRuleEngine(), properties);
        login(USER_ID);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    // ==================== 规则直判 ====================

    @Test
    void classifyMail_ruleDecisive_savesAutoApprovedWithoutModel() {
        MailMessage mail = mail("应聘 Java 开发工程师", "HR", "hr@corp.example.com",
                "李四-简历.pdf", "CIPHER");
        when(messageMapper.selectById(MAIL_ID)).thenReturn(mail);
        when(encryptor.decrypt("CIPHER")).thenReturn("教育经历：某某大学\n工作经历：某某公司");

        service.classifyMail(USER_ID, MAIL_ID);

        MailClassification saved = captureClassificationInsert();
        assertThat(saved.getStatus()).isEqualTo(MailClassifyService.STATUS_AUTO_APPROVED);
        assertThat(saved.getIsResume()).isEqualTo(1);
        assertThat(saved.getAiIsResume()).isEqualTo(1);
        assertThat(saved.getJudgeSource()).isEqualTo("RULE");
        assertThat(saved.getConfidence()).isGreaterThanOrEqualTo(0.85);
        // 规则已能定论时不应调用模型
        verify(modelFactory, never()).build(any(LlmModelConfig.class), any(Duration.class));
        // 自动标注回流
        verify(labelMapper).insert(any(MailClassificationLabel.class));
    }

    @Test
    void classifyMail_alreadyClassified_skips() {
        when(messageMapper.selectById(MAIL_ID)).thenReturn(mail("主题", "张三", "a@b.com", null, "CIPHER"));
        when(classificationMapper.selectOne(any(QueryWrapper.class))).thenReturn(new MailClassification());

        service.classifyMail(USER_ID, MAIL_ID);

        verify(classificationMapper, never()).insert(any(MailClassification.class));
        verify(labelMapper, never()).insert(any(MailClassificationLabel.class));
    }

    // ==================== LLM 判定 ====================

    @Test
    void classifyMail_llmLowConfidence_goesPendingReview() {
        MailMessage mail = mail("简历咨询", "HR", "hr@corp.example.com", null, "CIPHER");
        when(messageMapper.selectById(MAIL_ID)).thenReturn(mail);
        when(encryptor.decrypt("CIPHER")).thenReturn("想了解一下贵公司的岗位情况");
        stubLlm("{\"isResume\": true, \"confidence\": 0.6, \"reason\": \"疑似简历投递\"}");

        service.classifyMail(USER_ID, MAIL_ID);

        MailClassification saved = captureClassificationInsert();
        assertThat(saved.getStatus()).isEqualTo(MailClassifyService.STATUS_PENDING);
        // 置信度不足：不强制给出最终结果，但保留 AI 初步判定
        assertThat(saved.getIsResume()).isNull();
        assertThat(saved.getAiIsResume()).isEqualTo(1);
        assertThat(saved.getJudgeSource()).isEqualTo("LLM");
        assertThat(saved.getModelId()).isEqualTo("test-model");
        assertThat(saved.getConfidence()).isEqualTo(0.6);
    }

    @Test
    void classifyMail_llmHighConfidence_autoApproved() {
        MailMessage mail = mail("简历咨询", "HR", "hr@corp.example.com", null, "CIPHER");
        when(messageMapper.selectById(MAIL_ID)).thenReturn(mail);
        when(encryptor.decrypt("CIPHER")).thenReturn("想了解一下贵公司的岗位情况");
        stubLlm("{\"isResume\": true, \"confidence\": 0.92, \"reason\": \"正文包含简历结构\"}");

        service.classifyMail(USER_ID, MAIL_ID);

        MailClassification saved = captureClassificationInsert();
        assertThat(saved.getStatus()).isEqualTo(MailClassifyService.STATUS_AUTO_APPROVED);
        assertThat(saved.getIsResume()).isEqualTo(1);
        assertThat(saved.getAiIsResume()).isEqualTo(1);
        assertThat(saved.getConfidence()).isEqualTo(0.92);
    }

    @Test
    void classifyMail_invalidJson_goesPendingReviewWithZeroConfidence() {
        MailMessage mail = mail("简历咨询", "HR", "hr@corp.example.com", null, "CIPHER");
        when(messageMapper.selectById(MAIL_ID)).thenReturn(mail);
        when(encryptor.decrypt("CIPHER")).thenReturn("想了解一下贵公司的岗位情况");
        stubLlm("抱歉，我无法判断这封邮件");

        service.classifyMail(USER_ID, MAIL_ID);

        MailClassification saved = captureClassificationInsert();
        assertThat(saved.getStatus()).isEqualTo(MailClassifyService.STATUS_PENDING);
        assertThat(saved.getIsResume()).isNull();
        assertThat(saved.getAiIsResume()).isNull();
        assertThat(saved.getConfidence()).isZero();
        assertThat(saved.getReason()).contains("JSON");
    }

    // ==================== 人工审核 ====================

    @Test
    void review_pending_updatesStatusAndWritesManualLabel() {
        MailClassification pending = pendingClassification(USER_ID);
        when(classificationMapper.selectById(5L)).thenReturn(pending);
        MailMessage mail = mail("应聘简历", "李四", "lisi@example.com", "简历.pdf", "CIPHER");
        when(messageMapper.selectById(MAIL_ID)).thenReturn(mail);
        when(encryptor.decrypt("CIPHER")).thenReturn("正文");
        when(mailboxMapper.selectById(MAILBOX_ID)).thenReturn(mailbox());

        MailClassificationDetailVO vo = service.review(5L, true);

        ArgumentCaptor<MailClassification> updateCaptor = ArgumentCaptor.forClass(MailClassification.class);
        verify(classificationMapper).updateById(updateCaptor.capture());
        MailClassification updated = updateCaptor.getValue();
        assertThat(updated.getStatus()).isEqualTo(MailClassifyService.STATUS_MANUAL_APPROVED);
        assertThat(updated.getIsResume()).isEqualTo(1);
        assertThat(updated.getSyncedToResume()).isEqualTo(1);
        assertThat(updated.getReviewBy()).isEqualTo(USER_ID);
        assertThat(updated.getReviewTime()).isNotNull();

        ArgumentCaptor<MailClassificationLabel> labelCaptor =
                ArgumentCaptor.forClass(MailClassificationLabel.class);
        verify(labelMapper).insert(labelCaptor.capture());
        MailClassificationLabel label = labelCaptor.getValue();
        assertThat(label.getLabel()).isEqualTo(1);
        assertThat(label.getLabelSource()).isEqualTo("MANUAL");
        assertThat(label.getOperatorId()).isEqualTo(USER_ID);

        assertThat(vo.getStatus()).isEqualTo(MailClassifyService.STATUS_MANUAL_APPROVED);
        assertThat(vo.getMailboxEmail()).isEqualTo("user@example.com");
    }

    @Test
    void review_alreadyReviewed_rejects() {
        MailClassification reviewed = pendingClassification(USER_ID);
        reviewed.setStatus(MailClassifyService.STATUS_MANUAL_APPROVED);
        when(classificationMapper.selectById(5L)).thenReturn(reviewed);

        assertThatThrownBy(() -> service.review(5L, false))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无需重复审核");
        verify(classificationMapper, never()).updateById(any(MailClassification.class));
    }

    @Test
    void review_otherUsersRecord_returns403() {
        when(classificationMapper.selectById(5L)).thenReturn(pendingClassification(999L));

        assertThatThrownBy(() -> service.review(5L, true))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
        verify(classificationMapper, never()).updateById(any(MailClassification.class));
    }

    // ==================== 统计 ====================

    @Test
    void stats_computesAccuracyFromManualLabels() {
        when(classificationMapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        MailClassification correct = reviewed(1, 1);
        MailClassification wrong = reviewed(0, 1);
        when(classificationMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of(correct, wrong));
        Map<String, Object> avg = new HashMap<>();
        avg.put("avg_cost", 12.5D);
        when(classificationMapper.selectMaps(any(QueryWrapper.class))).thenReturn(List.of(avg));

        ClassifyStatsVO stats = service.stats();

        assertThat(stats.getAccuracySample()).isEqualTo(2);
        assertThat(stats.getAutoAccuracy()).isEqualTo(0.5);
        assertThat(stats.getAvgCostMs()).isEqualTo(12.5);
    }

    // ==================== 测试辅助 ====================

    private void stubLlm(String reply) {
        LlmModelConfig config = new LlmModelConfig();
        config.setModelId("test-model");
        when(llmModelService.resolveActiveModelForUser(USER_ID)).thenReturn(config);
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.chat(anyString())).thenReturn(reply);
        when(modelFactory.build(eq(config), any(Duration.class))).thenReturn(chatModel);
    }

    private MailClassification captureClassificationInsert() {
        ArgumentCaptor<MailClassification> captor = ArgumentCaptor.forClass(MailClassification.class);
        verify(classificationMapper).insert(captor.capture());
        return captor.getValue();
    }

    private MailMessage mail(String subject, String fromName, String fromAddr,
                             String attachmentNames, String bodyCipher) {
        MailMessage mail = new MailMessage();
        mail.setId(MAIL_ID);
        mail.setUserId(USER_ID);
        mail.setMailboxId(MAILBOX_ID);
        mail.setSubject(subject);
        mail.setFromName(fromName);
        mail.setFromAddr(fromAddr);
        mail.setAttachmentNames(attachmentNames);
        mail.setBodyCipher(bodyCipher);
        mail.setSnippet("摘要");
        return mail;
    }

    private MailClassification pendingClassification(Long userId) {
        MailClassification entity = new MailClassification();
        entity.setId(5L);
        entity.setMailId(MAIL_ID);
        entity.setMailboxId(MAILBOX_ID);
        entity.setUserId(userId);
        entity.setStatus(MailClassifyService.STATUS_PENDING);
        entity.setAiIsResume(1);
        entity.setConfidence(0.6D);
        entity.setSubject("应聘简历");
        return entity;
    }

    private MailClassification reviewed(int aiIsResume, int isResume) {
        MailClassification entity = new MailClassification();
        entity.setAiIsResume(aiIsResume);
        entity.setIsResume(isResume);
        return entity;
    }

    private UserMailbox mailbox() {
        UserMailbox box = new UserMailbox();
        box.setId(MAILBOX_ID);
        box.setUserId(USER_ID);
        box.setEmail("user@example.com");
        return box;
    }

    private void login(Long userId) {
        CurrentUser me = new CurrentUser(userId, "tester", "USER");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(me, null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
