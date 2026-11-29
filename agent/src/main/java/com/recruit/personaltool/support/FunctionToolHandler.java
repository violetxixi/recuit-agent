package com.recruit.personaltool.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.BusinessException;
import com.recruit.personaltool.entity.PersonalTool;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Map;

/**
 * 自定义函数工具处理器。
 * <p>
 * 不执行任意脚本，只渲染受限表达式模板（见 {@link TemplateRenderer}）：
 * <pre>
 * 例：{"template": "{\"result\": \"{{args.keyword}} 共 {{args.count}}} 条\"}", "resultMode": "JSON"}
 * </pre>
 * 模板可引用 {@code args.*}、{@code user.id}、{@code tool.code}、{@code now}、{@code uuid}，
 * 支持 if/else 与 json/url 过滤器。resultMode=JSON 时尝试把渲染结果解析为 JSON 对象。
 */
@Component
public class FunctionToolHandler implements PersonalToolHandler {

    private final ObjectMapper objectMapper;
    private final TemplateRenderer renderer;

    public FunctionToolHandler(ObjectMapper objectMapper, TemplateRenderer renderer) {
        this.objectMapper = objectMapper;
        this.renderer = renderer;
    }

    @Override
    public String type() {
        return "FUNCTION";
    }

    @Override
    public Object execute(PersonalToolExecution execution) {
        PersonalTool tool = execution.getTool();
        Map<String, Object> config = ToolConfig.read(objectMapper, tool);
        String template = ToolConfig.text(config, "template");
        if (template == null) {
            throw new BusinessException("自定义函数未配置执行模板");
        }
        Map<String, Object> variables = TemplateRenderer.variables(
                execution.getArgs(), execution.getUserId(), tool.getToolCode(), tool.getToolName());
        String rendered = renderer.render(template, variables);
        String resultMode = ToolConfig.text(config, "resultMode", "TEXT").toUpperCase(Locale.ROOT);
        if ("JSON".equals(resultMode)) {
            try {
                return objectMapper.readValue(rendered, Object.class);
            } catch (Exception e) {
                // 模板配置为 JSON 但渲染结果不合法：返回原文，便于用户在测试面板直接看到问题
                return rendered;
            }
        }
        return rendered;
    }
}
