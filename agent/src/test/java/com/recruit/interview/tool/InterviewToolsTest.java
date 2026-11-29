package com.recruit.interview.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.conversation.dto.PageResult;
import com.recruit.interview.dto.InterviewInvitationVO;
import com.recruit.interview.service.InterviewInvitationService;
import com.recruit.tool.support.AgentToolExecutor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * InterviewTools（P0 只读三件套）单元测试：列表字段、状态归一、非法状态拦截。
 * Service 全部 mock，执行器使用真实线程池（daemon）。
 */
@ExtendWith(MockitoExtension.class)
class InterviewToolsTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock private InterviewInvitationService invitationService;

    private AgentToolExecutor executor;
    private InterviewTools tools;

    @BeforeEach
    void setUp() {
        executor = new AgentToolExecutor(objectMapper);
        tools = new InterviewTools(invitationService, executor);
    }

    @AfterEach
    void tearDown() {
        executor.shutdown();
    }

    @Test
    void listInterviewInvitations_returnsRecords() throws Exception {
        InterviewInvitationVO vo = new InterviewInvitationVO();
        vo.setId(21L);
        vo.setResumeName("张三");
        vo.setJdTitle("Java 开发工程师");
        vo.setCandidateName("张三");
        vo.setScore(new BigDecimal("86"));
        vo.setStatus("PENDING_CONFIRM");
        when(invitationService.list(eq("PENDING_CONFIRM"), eq(1), eq(10)))
                .thenReturn(new PageResult<>(1, 10, 1L, List.of(vo)));

        String json = tools.listInterviewInvitations("PENDING_CONFIRM", 10);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isTrue();
        assertThat(node.get("data").get("total").asLong()).isEqualTo(1L);
        JsonNode record = node.get("data").get("records").get(0);
        assertThat(record.get("id").asLong()).isEqualTo(21L);
        assertThat(record.get("status").asText()).isEqualTo("PENDING_CONFIRM");
        assertThat(record.get("resumeName").asText()).isEqualTo("张三");
    }

    @Test
    void listInterviewInvitations_normalizesLowerCaseStatus() throws Exception {
        when(invitationService.list(eq("CONFIRMED"), eq(1), eq(10)))
                .thenReturn(new PageResult<>(1, 10, 0L, List.of()));

        String json = tools.listInterviewInvitations("confirmed", 10);

        assertThat(json).contains("\"success\":true");
        verify(invitationService).list(eq("CONFIRMED"), eq(1), eq(10));
    }

    @Test
    void listInterviewInvitations_invalidStatus_returnsError() throws Exception {
        String json = tools.listInterviewInvitations("WHATEVER", 10);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isFalse();
        assertThat(node.get("message").asText()).contains("非法的邀约状态");
        verify(invitationService, never()).list(anyString(), anyInt(), anyInt());
    }

    @Test
    void listInterviewInvitations_nullStatus_listsAll() throws Exception {
        when(invitationService.list(isNull(), eq(1), eq(10)))
                .thenReturn(new PageResult<>(1, 10, 0L, List.of()));

        tools.listInterviewInvitations(null, 10);

        verify(invitationService).list(isNull(), eq(1), eq(10));
    }
}
