package com.recruit.personaltool.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.auth.CurrentUser;
import com.recruit.common.BusinessException;
import com.recruit.llm.service.AesEncryptor;
import com.recruit.personaltool.config.PersonalToolProperties;
import com.recruit.personaltool.dto.PersonalToolSaveRequest;
import com.recruit.personaltool.dto.PersonalToolVO;
import com.recruit.personaltool.entity.PersonalMcpTool;
import com.recruit.personaltool.entity.PersonalTool;
import com.recruit.personaltool.mapper.PersonalToolMapper;
import com.recruit.personaltool.support.ParamValidator;
import com.recruit.personaltool.support.PersonalToolDispatcher;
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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * PersonalToolService 单元测试：用户隔离、编码校验、凭据脱敏/保留、MCP 参数自动推导。
 */
@ExtendWith(MockitoExtension.class)
class PersonalToolServiceTest {

    @Mock private PersonalToolMapper mapper;
    @Mock private PersonalMcpServerService mcpServerService;
    @Mock private PersonalToolDispatcher dispatcher;
    @Mock private PersonalToolRegistry registry;
    @Mock private AesEncryptor aesEncryptor;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private PersonalToolService service;

    @BeforeEach
    void setUp() {
        PersonalToolProperties properties = new PersonalToolProperties();
        service = new PersonalToolService(mapper, mcpServerService, new ParamValidator(objectMapper),
                dispatcher, registry, aesEncryptor, objectMapper, properties);
        login(7L);
        lenient().when(mapper.selectCount(any())).thenReturn(0L);
        lenient().when(aesEncryptor.encrypt(anyString())).thenReturn("cipher");
        lenient().when(mapper.insert(any(PersonalTool.class))).thenAnswer(invocation -> {
            PersonalTool tool = invocation.getArgument(0);
            tool.setId(1L);
            return 1;
        });
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void create_httpTool_encryptsSecretAndMasksVo() {
        PersonalToolSaveRequest request = new PersonalToolSaveRequest();
        request.setToolCode("query_weather");
        request.setToolName("天气查询");
        request.setToolType("HTTP");
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("method", "GET");
        config.put("url", "https://api.example.com/weather");
        request.setConfig(config);
        request.setSecret("abc");
        request.setTimeoutMs(5000);

        PersonalToolVO vo = service.create(request);

        assertThat(vo.getId()).isEqualTo(1L);
        assertThat(vo.isHasSecret()).isTrue();
        assertThat(vo.getSecretMasked()).isEqualTo("****");
        verify(aesEncryptor).encrypt("abc");
        verify(registry).invalidate(7L);
    }

    @Test
    void create_invalidCode_throws() {
        PersonalToolSaveRequest request = new PersonalToolSaveRequest();
        request.setToolCode("Bad-Code");
        request.setToolName("非法编码");
        request.setToolType("FUNCTION");
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("template", "hi");
        request.setConfig(config);

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("工具编码不合法");
    }

    @Test
    void get_otherUsersTool_forbidden() {
        PersonalTool tool = new PersonalTool();
        tool.setId(5L);
        tool.setUserId(8L);
        when(mapper.selectById(5L)).thenReturn(tool);

        assertThatThrownBy(() -> service.get(5L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无权访问他人的个人工具");
    }

    @Test
    void update_secretMasked_keepsExistingCipher() {
        PersonalTool tool = existingFunctionTool();
        when(mapper.selectById(5L)).thenReturn(tool);
        lenient().when(mapper.updateById(any(PersonalTool.class))).thenReturn(1);

        PersonalToolSaveRequest request = new PersonalToolSaveRequest();
        request.setToolCode("greet");
        request.setToolName("问候");
        request.setToolType("FUNCTION");
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("template", "hello");
        request.setConfig(config);
        request.setSecret("****");

        service.update(5L, request);

        ArgumentCaptor<PersonalTool> captor = ArgumentCaptor.forClass(PersonalTool.class);
        verify(mapper).updateById(captor.capture());
        assertThat(captor.getValue().getSecretCipher()).isEqualTo("old-cipher");
        verify(aesEncryptor, never()).encrypt(anyString());
    }

    @Test
    void create_mcpTool_derivesParamsFromRemoteSchema() {
        PersonalToolSaveRequest request = new PersonalToolSaveRequest();
        request.setToolCode("mcp_echo");
        request.setToolName("MCP 回显");
        request.setToolType("MCP");
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("serverId", 3);
        config.put("remoteTool", "echo");
        request.setConfig(config);

        PersonalMcpTool remote = new PersonalMcpTool();
        remote.setName("echo");
        remote.setInputSchema("""
                {"type":"object","properties":{"text":{"type":"string","description":"文本"}},"required":["text"]}
                """);
        when(mcpServerService.requireDiscoveredTool(7L, 3L, "echo")).thenReturn(remote);

        service.create(request);

        ArgumentCaptor<PersonalTool> captor = ArgumentCaptor.forClass(PersonalTool.class);
        verify(mapper).insert(captor.capture());
        assertThat(captor.getValue().getParamSchema()).contains("text");
    }

    @Test
    void test_delegatesToDispatcherAndParsesJson() {
        PersonalTool tool = existingFunctionTool();
        when(mapper.selectById(5L)).thenReturn(tool);
        when(dispatcher.executeForTest(eq(tool), any()))
                .thenReturn("{\"success\":true,\"data\":\"ok\"}");

        Object result = service.test(5L, Map.of());

        assertThat(result).isInstanceOf(Map.class);
        assertThat(((Map<?, ?>) result).get("data")).isEqualTo("ok");
    }

    private PersonalTool existingFunctionTool() {
        PersonalTool tool = new PersonalTool();
        tool.setId(5L);
        tool.setUserId(7L);
        tool.setToolCode("greet");
        tool.setToolName("问候");
        tool.setToolType("FUNCTION");
        tool.setParamSchema("[]");
        tool.setConfigJson("{\"template\":\"hi\"}");
        tool.setSecretCipher("old-cipher");
        tool.setEnabled(1);
        tool.setNeedConfirm(0);
        tool.setTimeoutMs(5000);
        return tool;
    }

    private void login(Long userId) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new CurrentUser(userId, "tester", "USER"), null, List.of()));
    }
}
