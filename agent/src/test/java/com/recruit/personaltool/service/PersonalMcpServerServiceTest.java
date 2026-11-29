package com.recruit.personaltool.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.auth.CurrentUser;
import com.recruit.common.BusinessException;
import com.recruit.llm.service.AesEncryptor;
import com.recruit.personaltool.entity.PersonalMcpServer;
import com.recruit.personaltool.entity.PersonalTool;
import com.recruit.personaltool.mapper.PersonalMcpServerMapper;
import com.recruit.personaltool.mapper.PersonalMcpToolMapper;
import com.recruit.personaltool.mapper.PersonalToolMapper;
import com.recruit.personaltool.support.McpJsonRpcClient;
import com.recruit.personaltool.support.McpServerInfo;
import com.recruit.personaltool.support.OutboundUrlGuard;
import com.recruit.personaltool.support.PersonalToolRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * PersonalMcpServerService 单元测试：用户隔离、停用校验、引用保护、连通性状态回写。
 */
@ExtendWith(MockitoExtension.class)
class PersonalMcpServerServiceTest {

    @Mock private PersonalMcpServerMapper serverMapper;
    @Mock private PersonalMcpToolMapper toolMapper;
    @Mock private PersonalToolMapper personalToolMapper;
    @Mock private AesEncryptor aesEncryptor;
    @Mock private McpJsonRpcClient client;
    @Mock private OutboundUrlGuard urlGuard;
    @Mock private PersonalToolRegistry registry;

    private PersonalMcpServerService service;

    @BeforeEach
    void setUp() {
        service = new PersonalMcpServerService(serverMapper, toolMapper, personalToolMapper,
                aesEncryptor, new ObjectMapper(), client, urlGuard, registry);
        login(7L);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void getConnection_otherUsersServer_forbidden() {
        PersonalMcpServer server = server(8L, 1);
        when(serverMapper.selectById(1L)).thenReturn(server);

        assertThatThrownBy(() -> service.getConnection(7L, 1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无权访问他人的 MCP 服务器");
    }

    @Test
    void getConnection_disabledServer_rejected() {
        PersonalMcpServer server = server(7L, 0);
        when(serverMapper.selectById(1L)).thenReturn(server);

        assertThatThrownBy(() -> service.getConnection(7L, 1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已停用");
    }

    @Test
    void delete_referencedByPersonalTool_rejected() {
        PersonalMcpServer server = server(7L, 1);
        when(serverMapper.selectById(1L)).thenReturn(server);
        PersonalTool tool = new PersonalTool();
        tool.setId(9L);
        tool.setUserId(7L);
        tool.setToolName("引用工具");
        tool.setToolType("MCP");
        tool.setConfigJson("{\"serverId\":1,\"remoteTool\":\"echo\"}");
        when(personalToolMapper.selectList(any())).thenReturn(List.of(tool));

        assertThatThrownBy(() -> service.delete(1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("引用");
    }

    @Test
    void test_success_updatesConnectedStatus() {
        PersonalMcpServer server = server(7L, 1);
        when(serverMapper.selectById(1L)).thenReturn(server);
        when(client.initialize(any())).thenReturn(new McpServerInfo("mock", "1.0", "2025-06-18"));

        McpServerInfo info = service.test(1L);

        assertThat(info.name()).isEqualTo("mock");
        ArgumentCaptor<PersonalMcpServer> captor = ArgumentCaptor.forClass(PersonalMcpServer.class);
        verify(serverMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo("CONNECTED");
        assertThat(captor.getValue().getRemoteServerName()).isEqualTo("mock");
    }

    @Test
    void test_failure_marksErrorAndRethrows() {
        PersonalMcpServer server = server(7L, 1);
        when(serverMapper.selectById(1L)).thenReturn(server);
        when(client.initialize(any())).thenThrow(new BusinessException("连接被拒绝"));

        assertThatThrownBy(() -> service.test(1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("连接被拒绝");

        ArgumentCaptor<PersonalMcpServer> captor = ArgumentCaptor.forClass(PersonalMcpServer.class);
        verify(serverMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo("ERROR");
        assertThat(captor.getValue().getLastError()).contains("连接被拒绝");
    }

    private PersonalMcpServer server(Long userId, int enabled) {
        PersonalMcpServer server = new PersonalMcpServer();
        server.setId(1L);
        server.setUserId(userId);
        server.setServerName("测试服务");
        server.setEndpointUrl("https://example.com/mcp");
        server.setAuthType("NONE");
        server.setEnabled(enabled);
        server.setStatus("UNKNOWN");
        return server;
    }

    private void login(Long userId) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new CurrentUser(userId, "tester", "USER"), null, List.of()));
    }
}
