package com.recruit.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.agent.subagent.SubAgentFactory;
import com.recruit.agent.subagent.SubAgentType;
import com.recruit.eval.service.ToolCallLogService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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
 * AgentDelegationTools 单元测试：开关关闭快速失败、空问题校验、成功委派协议与日志。
 * 子 Agent 工厂与日志服务均 mock，不发起模型调用。
 */
@ExtendWith(MockitoExtension.class)
class AgentDelegationToolsTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock private SubAgentFactory subAgentFactory;
    @Mock private ToolCallLogService toolCallLogService;

    private AgentDelegationTools tools;

    @BeforeEach
    void setUp() {
        tools = new AgentDelegationTools(subAgentFactory, objectMapper, toolCallLogService, code -> true, 30);
    }

    @AfterEach
    void tearDown() {
        tools.shutdown();
    }

    @Test
    void askMailAgent_disabled_returnsReadableError() throws Exception {
        when(subAgentFactory.isEnabled()).thenReturn(false);

        JsonNode body = objectMapper.readTree(tools.askMailAgent("看看最新邮件"));

        assertThat(body.get("success").asBoolean()).isFalse();
        assertThat(body.get("message").asText()).contains("未启用");
        verify(subAgentFactory, never()).ask(any(), anyString());
    }

    @Test
    void askMailAgent_disabledByToolSwitch_returnsReadableError() throws Exception {
        // 委派工具也必须受 agent_tool.enabled 管控，不能绕过统一启停
        tools.shutdown();
        tools = new AgentDelegationTools(subAgentFactory, objectMapper, toolCallLogService, code -> false, 30);

        JsonNode body = objectMapper.readTree(tools.askMailAgent("看看最新邮件"));

        assertThat(body.get("success").asBoolean()).isFalse();
        assertThat(body.get("message").asText()).contains("停用");
        verify(subAgentFactory, never()).ask(any(), anyString());
    }

    @Test
    void askRecruitFlowAgent_blankQuestion_rejectedBeforeDelegation() throws Exception {
        when(subAgentFactory.isEnabled()).thenReturn(true);

        JsonNode body = objectMapper.readTree(tools.askRecruitFlowAgent("  "));

        assertThat(body.get("success").asBoolean()).isFalse();
        assertThat(body.get("message").asText()).contains("不能为空");
        verify(subAgentFactory, never()).ask(any(), anyString());
    }

    @Test
    void askResumeAgent_success_returnsAgentReplyAndRecordsLog() throws Exception {
        when(subAgentFactory.isEnabled()).thenReturn(true);
        when(subAgentFactory.ask(eq(SubAgentType.RESUME), eq("查一下我的简历"))).thenReturn("共 3 份简历");

        JsonNode body = objectMapper.readTree(tools.askResumeAgent("查一下我的简历"));

        assertThat(body.get("success").asBoolean()).isTrue();
        assertThat(body.get("data").get("agent").asText()).isEqualTo("resume");
        assertThat(body.get("data").get("reply").asText()).isEqualTo("共 3 份简历");
        // 评测日志：委派工具同样落一条，成功标记为 true
        verify(toolCallLogService).recordAsync(eq("askResumeAgent"), isNull(), eq(true), anyLong());
    }
}
