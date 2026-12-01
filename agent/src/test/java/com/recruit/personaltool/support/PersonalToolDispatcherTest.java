package com.recruit.personaltool.support;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.BusinessException;
import com.recruit.llm.service.AesEncryptor;
import com.recruit.personaltool.config.PersonalToolProperties;
import com.recruit.personaltool.entity.PersonalTool;
import com.recruit.personaltool.service.PersonalMcpServerService;
import com.recruit.personaltool.service.PersonalToolCallLogService;
import com.recruit.tool.support.PendingAction;
import com.recruit.tool.support.PendingActionRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * PersonalToolDispatcher 单元测试：统一入口的参数校验、确认门禁、超时与异常归一化。
 * <p>
 * 真实注册 FunctionToolHandler，外部依赖全部 mock，不发起网络/数据库调用。
 */
@ExtendWith(MockitoExtension.class)
class PersonalToolDispatcherTest {

    @Mock private PersonalToolRegistry registry;
    @Mock private PendingActionRegistry pendingActionRegistry;
    @Mock private PersonalToolCallLogService callLogService;
    @Mock private PersonalMcpServerService mcpServerService;
    @Mock private AesEncryptor aesEncryptor;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final PersonalToolProperties properties = new PersonalToolProperties();
    private ParamValidator paramValidator;
    private PersonalToolDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        paramValidator = new ParamValidator(objectMapper);
        FunctionToolHandler function = new FunctionToolHandler(objectMapper,
                new TemplateRenderer(objectMapper));
        dispatcher = new PersonalToolDispatcher(registry, paramValidator, List.of(function),
                objectMapper, pendingActionRegistry, callLogService, mcpServerService,
                aesEncryptor, properties);
    }

    @Test
    void execute_withoutLogin_returnsLoginHint() throws Exception {
        Map<String, Object> body = parse(dispatcher.execute(null, "greet", "{}"));
        assertThat(body.get("success")).isEqualTo(false);
        assertThat(String.valueOf(body.get("message"))).contains("请先登录");
    }

    @Test
    void execute_toolNotFound_returnsHint() throws Exception {
        when(registry.findEnabled(7L, "missing")).thenReturn(null);
        Map<String, Object> body = parse(dispatcher.execute(7L, "missing", "{}"));
        assertThat(body.get("success")).isEqualTo(false);
        assertThat(String.valueOf(body.get("message"))).contains("不存在或已停用");
    }

    @Test
    void execute_functionTool_returnsData() throws Exception {
        PersonalTool tool = functionTool("{\"template\":\"你好 {{args.name}}\"}");
        tool.setParamSchema("[{\"name\":\"name\",\"type\":\"string\",\"required\":true}]");
        when(registry.findEnabled(7L, "greet")).thenReturn(tool);

        Map<String, Object> body = parse(dispatcher.execute(7L, "greet", "{\"name\":\"张三\"}"));

        assertThat(body.get("success")).isEqualTo(true);
        assertThat(body.get("data")).isEqualTo("你好 张三");
    }

    @Test
    void execute_missingRequiredParam_returnsBusinessError() throws Exception {
        PersonalTool tool = functionTool("{\"template\":\"你好 {{args.name}}\"}");
        tool.setParamSchema("[{\"name\":\"name\",\"type\":\"string\",\"required\":true}]");
        when(registry.findEnabled(7L, "greet")).thenReturn(tool);

        Map<String, Object> body = parse(dispatcher.execute(7L, "greet", "{}"));

        assertThat(body.get("success")).isEqualTo(false);
        assertThat(String.valueOf(body.get("message"))).contains("缺少必填参数");
    }

    @Test
    void execute_needConfirm_returnsPendingActionWithoutExecution() throws Exception {
        PersonalTool tool = functionTool("{\"template\":\"执行了\"}");
        tool.setNeedConfirm(1);
        when(registry.findEnabled(7L, "greet")).thenReturn(tool);
        PendingAction action = new PendingAction("pending-1", 7L, null, "greet", "key",
                "个人工具：问候", "工具编码：greet", "请确认", Long.MAX_VALUE,
                SecurityContextHolder.createEmptyContext(), null,
                () -> "{\"success\":true}");
        when(pendingActionRegistry.createOrGet(eq(7L), any(), eq("greet"), anyString(),
                anyString(), anyString(), anyString(), any())).thenReturn(action);

        Map<String, Object> body = parse(dispatcher.execute(7L, "greet", "{}"));

        assertThat(body.get("code")).isEqualTo("NEED_CONFIRM");
        assertThat(body.get("pendingActionId")).isEqualTo("pending-1");
        verify(pendingActionRegistry).createOrGet(eq(7L), any(), eq("greet"), anyString(),
                anyString(), anyString(), anyString(), any());
    }

    @Test
    void execute_handlerTimeout_returnsTimeoutMessage() throws Exception {
        PersonalToolHandler slow = new PersonalToolHandler() {
            @Override
            public String type() {
                return "SLOW";
            }

            @Override
            public Object execute(PersonalToolExecution execution) {
                try {
                    Thread.sleep(3000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return "late";
            }
        };
        PersonalToolDispatcher slowDispatcher = new PersonalToolDispatcher(registry, paramValidator,
                List.of(slow), objectMapper, pendingActionRegistry, callLogService, mcpServerService,
                aesEncryptor, properties);
        PersonalTool tool = new PersonalTool();
        tool.setId(1L);
        tool.setUserId(7L);
        tool.setToolCode("slow_tool");
        tool.setToolType("SLOW");
        tool.setTimeoutMs(1000);
        when(registry.findEnabled(7L, "slow_tool")).thenReturn(tool);

        Map<String, Object> body = parse(slowDispatcher.execute(7L, "slow_tool", "{}"));

        assertThat(body.get("success")).isEqualTo(false);
        assertThat(String.valueOf(body.get("message"))).contains("超时");
    }

    @Test
    void execute_handlerBusinessException_returnsReadableMessage() throws Exception {
        PersonalToolHandler broken = new PersonalToolHandler() {
            @Override
            public String type() {
                return "BROKEN";
            }

            @Override
            public Object execute(PersonalToolExecution execution) {
                throw new BusinessException("外部服务不可用");
            }
        };
        PersonalToolDispatcher brokenDispatcher = new PersonalToolDispatcher(registry, paramValidator,
                List.of(broken), objectMapper, pendingActionRegistry, callLogService, mcpServerService,
                aesEncryptor, properties);
        PersonalTool tool = new PersonalTool();
        tool.setId(1L);
        tool.setUserId(7L);
        tool.setToolCode("broken_tool");
        tool.setToolType("BROKEN");
        tool.setTimeoutMs(5000);
        when(registry.findEnabled(7L, "broken_tool")).thenReturn(tool);

        Map<String, Object> body = parse(brokenDispatcher.execute(7L, "broken_tool", "{}"));

        assertThat(body.get("success")).isEqualTo(false);
        assertThat(String.valueOf(body.get("message"))).isEqualTo("外部服务不可用");
    }

    private PersonalTool functionTool(String config) {
        PersonalTool tool = new PersonalTool();
        tool.setId(1L);
        tool.setUserId(7L);
        tool.setToolCode("greet");
        tool.setToolName("问候");
        tool.setToolType("FUNCTION");
        tool.setConfigJson(config);
        tool.setTimeoutMs(5000);
        return tool;
    }

    private Map<String, Object> parse(String json) throws Exception {
        return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() { });
    }
}
