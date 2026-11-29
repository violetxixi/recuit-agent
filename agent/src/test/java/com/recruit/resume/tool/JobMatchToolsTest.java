package com.recruit.resume.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.conversation.dto.PageResult;
import com.recruit.resume.dto.JobVO;
import com.recruit.resume.dto.MatchResultVO;
import com.recruit.resume.service.JobDescriptionService;
import com.recruit.resume.service.MatchService;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * JobMatchTools（P0 只读三件套）单元测试：列表精简字段、总结截断、可选 id 参数校验。
 * Service 全部 mock，执行器使用真实线程池（daemon）。
 */
@ExtendWith(MockitoExtension.class)
class JobMatchToolsTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock private JobDescriptionService jobDescriptionService;
    @Mock private MatchService matchService;

    private AgentToolExecutor executor;
    private JobMatchTools tools;

    @BeforeEach
    void setUp() {
        executor = new AgentToolExecutor(objectMapper);
        tools = new JobMatchTools(jobDescriptionService, matchService, executor);
    }

    @AfterEach
    void tearDown() {
        executor.shutdown();
    }

    @Test
    void listJobs_returnsCompactRecordsWithoutRawContent() throws Exception {
        JobVO vo = new JobVO();
        vo.setId(9L);
        vo.setTitle("Java 开发工程师");
        vo.setDepartment("研发部");
        vo.setSalaryRange("20k-30k");
        vo.setKeywords("Java,Spring");
        vo.setRawContent("很长的 JD 原文");
        when(jobDescriptionService.list(isNull(), eq(1), eq(10)))
                .thenReturn(new PageResult<>(1, 10, 1L, List.of(vo)));

        String json = tools.listJobs(null, 10);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isTrue();
        assertThat(node.get("data").get("total").asLong()).isEqualTo(1L);
        JsonNode record = node.get("data").get("records").get(0);
        assertThat(record.get("id").asLong()).isEqualTo(9L);
        assertThat(record.get("title").asText()).isEqualTo("Java 开发工程师");
        // 列表不返回 JD 原文，避免上下文膨胀
        assertThat(record.has("rawContent")).isFalse();
    }

    @Test
    void listMatchResults_returnsScoresAndTruncatesSummary() throws Exception {
        MatchResultVO vo = new MatchResultVO();
        vo.setId(5L);
        vo.setResumeId(3L);
        vo.setResumeName("张三");
        vo.setJdId(9L);
        vo.setJdTitle("Java 开发工程师");
        vo.setTotalScore(new BigDecimal("88.5"));
        vo.setEducationScore(new BigDecimal("90"));
        vo.setSummary("总".repeat(400));
        when(matchService.list(eq(9L), eq(1), eq(10)))
                .thenReturn(new PageResult<>(1, 10, 1L, List.of(vo)));

        String json = tools.listMatchResults(9L, 10);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isTrue();
        JsonNode record = node.get("data").get("records").get(0);
        assertThat(record.get("totalScore").decimalValue()).isEqualByComparingTo("88.5");
        assertThat(record.get("summary").asText()).contains("总结过长已截断");
    }

    @Test
    void listMatchResults_invalidJdId_returnsError() throws Exception {
        String json = tools.listMatchResults(0L, 10);

        JsonNode node = objectMapper.readTree(json);
        assertThat(node.get("success").asBoolean()).isFalse();
        assertThat(node.get("message").asText()).contains("正整数");
        verify(matchService, never()).list(anyLong(), anyInt(), anyInt());
    }
}
