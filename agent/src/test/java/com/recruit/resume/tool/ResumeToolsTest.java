package com.recruit.resume.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.conversation.dto.PageResult;
import com.recruit.resume.dto.ResumeUpdateRequest;
import com.recruit.resume.dto.ResumeVO;
import com.recruit.resume.service.ResumeService;
import com.recruit.task.dto.AsyncTaskType;
import com.recruit.task.dto.AsyncTaskVO;
import com.recruit.task.service.AsyncTaskService;
import com.recruit.tool.support.AgentToolExecutor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ResumeTools 单元测试：列表精简字段与条数收敛、详情原文截断、写操作参数校验。
 * Service 全部 mock，执行器使用真实线程池（daemon），验证工具协议与参数边界。
 */
@ExtendWith(MockitoExtension.class)
class ResumeToolsTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock private ResumeService resumeService;
    @Mock private AsyncTaskService taskService;

    private AgentToolExecutor executor;
    private ResumeTools tools;

    @BeforeEach
    void setUp() {
        executor = new AgentToolExecutor(objectMapper);
        tools = new ResumeTools(resumeService, taskService, executor);
    }

    @AfterEach
    void tearDown() {
        executor.shutdown();
    }

    @Test
    void listResumes_returnsCompactRecordsAndClampsLimit() throws Exception {
        ResumeVO vo = new ResumeVO();
        vo.setId(3L);
        vo.setFileName("张三-简历.pdf");
        vo.setParseStatus("SUCCESS");
        vo.setName("张三");
        vo.setWorkYears(new BigDecimal("3.5"));
        when(resumeService.list(isNull(), eq("SUCCESS"), eq(1), eq(50)))
                .thenReturn(new PageResult<>(1, 50, 1L, List.of(vo)));

        String json = tools.listResumes(null, "SUCCESS", 500);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isTrue();
        assertThat(node.get("data").get("total").asLong()).isEqualTo(1L);
        JsonNode record = node.get("data").get("records").get(0);
        assertThat(record.get("id").asLong()).isEqualTo(3L);
        assertThat(record.get("name").asText()).isEqualTo("张三");
        // 列表不返回原文，避免上下文膨胀
        assertThat(record.has("rawText")).isFalse();
    }

    @Test
    void getResumeDetail_truncatesLongRawText() throws Exception {
        ResumeVO vo = new ResumeVO();
        vo.setId(3L);
        vo.setRawText("简".repeat(4000));
        when(resumeService.detail(3L)).thenReturn(vo);

        String json = tools.getResumeDetail(3L);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isTrue();
        String rawText = node.get("data").get("rawText").asText();
        assertThat(rawText).contains("简历原文过长已截断");
        assertThat(rawText.length()).isLessThan(4000);
    }

    @Test
    void reparseResume_invalidId_returnsError() throws Exception {
        String json = tools.reparseResume(-1L);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isFalse();
        assertThat(node.get("message").asText()).contains("正整数");
        verify(taskService, never()).submit(any(), anyLong(), anyString(), any());
    }

    @Test
    void reparseResume_submitsAsyncTaskAndReturnsTaskId() throws Exception {
        AsyncTaskVO task = new AsyncTaskVO();
        task.setId(77L);
        task.setTaskType("RESUME_REPARSE");
        task.setStatus("PENDING");
        when(taskService.submit(eq(AsyncTaskType.RESUME_REPARSE), eq(3L), anyString(), any()))
                .thenReturn(task);

        String json = tools.reparseResume(3L);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isTrue();
        assertThat(node.get("data").get("taskId").asLong()).isEqualTo(77L);
        assertThat(node.get("data").get("status").asText()).isEqualTo("PENDING");
    }

    @Test
    void updateResumeFields_negativeWorkYears_returnsError() throws Exception {
        String json = tools.updateResumeFields(3L, null, null, null, -1D,
                null, null, null, null, null);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isFalse();
        assertThat(node.get("message").asText()).contains("工作年限");
        verify(resumeService, never()).update(anyLong(), any(ResumeUpdateRequest.class));
    }

    @Test
    void updateResumeFields_passesOnlyProvidedFields() throws Exception {
        ResumeVO updated = new ResumeVO();
        updated.setId(3L);
        updated.setParseStatus("SUCCESS");
        updated.setPhone("13800000000");
        when(resumeService.update(eq(3L), any(ResumeUpdateRequest.class))).thenReturn(updated);

        String json = tools.updateResumeFields(3L, null, "13800000000", null, null,
                null, null, null, null, null);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isTrue();
        assertThat(node.get("data").get("phone").asText()).isEqualTo("13800000000");

        ArgumentCaptor<ResumeUpdateRequest> captor = ArgumentCaptor.forClass(ResumeUpdateRequest.class);
        verify(resumeService).update(eq(3L), captor.capture());
        ResumeUpdateRequest request = captor.getValue();
        assertThat(request.getPhone()).isEqualTo("13800000000");
        // 未传的字段保持 null（Service 只覆盖非 null 字段）
        assertThat(request.getName()).isNull();
        assertThat(request.getWorkYears()).isNull();
    }
}
