package com.recruit.personaltool.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.auth.CurrentUser;
import com.recruit.personaltool.config.PersonalToolProperties;
import com.recruit.personaltool.entity.PersonalTool;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.service.tool.ToolExecutor;
import dev.langchain4j.service.tool.ToolProviderResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * PersonalToolProvider 单元测试：按登录用户下发工具、未登录/查询异常降级、执行回调。
 */
@ExtendWith(MockitoExtension.class)
class PersonalToolProviderTest {

    @Mock private PersonalToolRegistry registry;
    @Mock private PersonalToolDispatcher dispatcher;

    private PersonalToolProvider provider;

    @BeforeEach
    void setUp() {
        ParamValidator validator = new ParamValidator(new ObjectMapper());
        provider = new PersonalToolProvider(registry, dispatcher, validator,
                new PersonalToolProperties());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void provideTools_notLoggedIn_returnsEmpty() {
        SecurityContextHolder.clearContext();

        ToolProviderResult result = provider.provideTools(null);

        assertThat(result.tools()).isEmpty();
    }

    @Test
    void provideTools_userTools_exposesSpecificationAndExecutor() {
        login(7L);
        PersonalTool tool = tool();
        when(registry.listEnabled(7L)).thenReturn(List.of(tool));
        when(dispatcher.execute(7L, "greet", "{\"name\":\"张三\"}"))
                .thenReturn("{\"success\":true}");

        ToolProviderResult result = provider.provideTools(null);

        assertThat(result.tools()).hasSize(1);
        ToolSpecification specification = result.tools().keySet().iterator().next();
        assertThat(specification.name()).isEqualTo("greet");
        assertThat(specification.parameters().properties()).containsKey("name");

        ToolExecutor executor = result.tools().values().iterator().next();
        String output = executor.execute(ToolExecutionRequest.builder()
                .name("greet")
                .arguments("{\"name\":\"张三\"}")
                .build(), null);
        assertThat(output).contains("\"success\":true");
    }

    @Test
    void provideTools_registryFailure_degradesToEmpty() {
        login(7L);
        when(registry.listEnabled(7L)).thenThrow(new RuntimeException("db down"));

        ToolProviderResult result = provider.provideTools(null);

        assertThat(result.tools()).isEmpty();
    }

    private PersonalTool tool() {
        PersonalTool tool = new PersonalTool();
        tool.setId(1L);
        tool.setUserId(7L);
        tool.setToolCode("greet");
        tool.setToolName("问候");
        tool.setDescription("向用户问好");
        tool.setToolType("FUNCTION");
        tool.setParamSchema("[{\"name\":\"name\",\"type\":\"string\",\"required\":true}]");
        tool.setConfigJson("{\"template\":\"hi\"}");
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
