package com.recruit.llm.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.recruit.auth.CurrentUser;
import com.recruit.common.BusinessException;
import com.recruit.llm.entity.ChatAttachment;
import com.recruit.llm.mapper.ChatAttachmentMapper;
import com.recruit.resume.support.DocumentTextExtractor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * ChatAttachmentService 单元测试：附件查询按用户隔离、id 校验、摘要压缩与截断。
 * Mapper 全部 mock，不连接数据库。
 */
@ExtendWith(MockitoExtension.class)
class ChatAttachmentServiceTest {

    private static final Long USER_ID = 7L;

    @Mock private ChatAttachmentMapper mapper;
    @Mock private DocumentTextExtractor textExtractor;

    private ChatAttachmentService service;

    @BeforeEach
    void setUp() {
        service = new ChatAttachmentService(mapper, textExtractor);
        login(USER_ID);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listRecent_queriesCurrentUserWithKeywordAndLimit() {
        ChatAttachment attachment = attachment(9L, "张三-简历.pdf");
        when(mapper.selectList(any())).thenReturn(List.of(attachment));

        List<ChatAttachment> rows = service.listRecent(" 简历 ", 500);

        assertThat(rows).containsExactly(attachment);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<QueryWrapper<ChatAttachment>> captor =
                ArgumentCaptor.forClass(QueryWrapper.class);
        verify(mapper).selectList(captor.capture());
        QueryWrapper<ChatAttachment> wrapper = captor.getValue();
        // 触发条件段生成后再取参数：user_id 固定为当前用户，关键词走 like，limit 收敛到 50
        String sql = wrapper.getSqlSegment();
        assertThat(sql).contains("user_id", "file_name", "LIMIT 50");
        assertThat(wrapper.getParamNameValuePairs().values())
                .contains(USER_ID, "%简历%");
    }

    @Test
    void getOwned_returnsCurrentUserAttachment() {
        ChatAttachment attachment = attachment(9L, "note.txt");
        when(mapper.selectOne(any())).thenReturn(attachment);

        assertThat(service.getOwned(9L)).isSameAs(attachment);
    }

    @Test
    void getOwned_missingOrNotOwned_throwsBusinessException() {
        when(mapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> service.getOwned(9L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("附件不存在或无权访问");
    }

    @Test
    void getOwned_invalidId_rejectedBeforeQuery() {
        assertThatThrownBy(() -> service.getOwned(0L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("正整数");
        verifyNoInteractions(mapper);
    }

    @Test
    void getOwned_withoutLogin_throwsUnauthorized() {
        SecurityContextHolder.clearContext();

        assertThatThrownBy(() -> service.getOwned(9L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("未登录");
        verifyNoInteractions(mapper);
    }

    @Test
    void summary_compressesWhitespaceAndTruncatesLongText() {
        assertThat(service.summary(null)).isEmpty();
        assertThat(service.summary("候选人\n\n  张三")).isEqualTo("候选人 张三");

        String summary = service.summary("x".repeat(130));
        assertThat(summary).hasSize(121).endsWith("…");
        assertThat(service.summary("短文本")).isEqualTo("短文本");
    }

    // ==================== 测试数据 ====================

    private void login(Long userId) {
        CurrentUser user = new CurrentUser(userId, "tester", "USER");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    private ChatAttachment attachment(Long id, String fileName) {
        ChatAttachment attachment = new ChatAttachment();
        attachment.setId(id);
        attachment.setUserId(USER_ID);
        attachment.setFileName(fileName);
        attachment.setFileType("pdf");
        attachment.setFileSize(2048L);
        attachment.setContentText("内容");
        attachment.setCreateTime(LocalDateTime.of(2026, 12, 1, 10, 0));
        return attachment;
    }
}
