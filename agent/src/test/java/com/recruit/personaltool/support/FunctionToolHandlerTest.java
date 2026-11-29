package com.recruit.personaltool.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.BusinessException;
import com.recruit.personaltool.entity.PersonalTool;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * FunctionToolHandler 单元测试：文本模板、JSON 结果、缺失模板异常。
 */
class FunctionToolHandlerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final FunctionToolHandler handler =
            new FunctionToolHandler(objectMapper, new TemplateRenderer(objectMapper));

    @Test
    void execute_textTemplate_returnsRenderedText() {
        PersonalTool tool = tool("{\"template\":\"你好 {{args.name}}，来自 {{tool.name}}\",\"resultMode\":\"TEXT\"}");
        Object result = handler.execute(execution(tool, Map.of("name", "张三")));
        assertThat(result).isEqualTo("你好 张三，来自 问候工具");
    }

    @Test
    void execute_jsonTemplate_returnsParsedObject() {
        PersonalTool tool = tool("{\"template\":\"{\\\"name\\\":\\\"{{args.name}}\\\",\\\"ok\\\":true}\",\"resultMode\":\"JSON\"}");
        Object result = handler.execute(execution(tool, Map.of("name", "张三")));
        assertThat(result).isInstanceOf(Map.class);
        assertThat(((Map<?, ?>) result).get("name")).isEqualTo("张三");
        assertThat(((Map<?, ?>) result).get("ok")).isEqualTo(true);
    }

    @Test
    void execute_invalidJsonTemplate_fallsBackToText() {
        PersonalTool tool = tool("{\"template\":\"not-json {{args.name}}\",\"resultMode\":\"JSON\"}");
        Object result = handler.execute(execution(tool, Map.of("name", "张三")));
        assertThat(result).isEqualTo("not-json 张三");
    }

    @Test
    void execute_missingTemplate_throws() {
        PersonalTool tool = tool("{}");
        assertThatThrownBy(() -> handler.execute(execution(tool, Map.of())))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("模板");
    }

    private PersonalTool tool(String config) {
        PersonalTool tool = new PersonalTool();
        tool.setId(1L);
        tool.setUserId(7L);
        tool.setToolCode("greet");
        tool.setToolName("问候工具");
        tool.setToolType("FUNCTION");
        tool.setConfigJson(config);
        return tool;
    }

    private PersonalToolExecution execution(PersonalTool tool, Map<String, Object> args) {
        return new PersonalToolExecution(7L, tool, args, "", null);
    }
}
