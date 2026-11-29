package com.recruit.personaltool.support;

import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.personaltool.config.PersonalToolProperties;
import com.recruit.personaltool.dto.ParamDefinition;
import com.recruit.personaltool.entity.PersonalTool;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonArraySchema;
import dev.langchain4j.model.chat.request.json.JsonBooleanSchema;
import dev.langchain4j.model.chat.request.json.JsonIntegerSchema;
import dev.langchain4j.model.chat.request.json.JsonNumberSchema;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.model.chat.request.json.JsonSchemaElement;
import dev.langchain4j.model.chat.request.json.JsonStringSchema;
import dev.langchain4j.service.tool.ToolExecutor;
import dev.langchain4j.service.tool.ToolProvider;
import dev.langchain4j.service.tool.ToolProviderRequest;
import dev.langchain4j.service.tool.ToolProviderResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 把当前登录用户的个人工具动态注入到 LangChain4j Agent。
 * <p>
 * 工作方式：
 * <ul>
 *   <li>{@code provideTools} 在每轮对话开始时被调用，捕获当时的 userId，
 *       只下发该用户"已启用"的个人工具；</li>
 *   <li>工具名直接用 {@code tool_code}，执行时回调 {@link PersonalToolDispatcher}，
 *       因此参数适配、超时、确认门禁、日志全部复用统一调度层；</li>
 *   <li>单轮最多下发 {@code personal-tool.max-exposed-tools} 个，避免挤占模型上下文；</li>
 *   <li>数据库异常时降级为"本轮没有个人工具"，绝不影响原有 Agent 对话。</li>
 * </ul>
 * 说明：LangChain4j 1.0.0 的 {@link ToolProvider} 是函数式接口，框架会在每次 AI 调用时
 * 重新执行 {@code provideTools}，因此按用户动态下发工具是天然安全的。
 */
@Component
public class PersonalToolProvider implements ToolProvider {

    private static final Logger log = LoggerFactory.getLogger(PersonalToolProvider.class);

    private final PersonalToolRegistry registry;
    private final PersonalToolDispatcher dispatcher;
    private final ParamValidator paramValidator;
    private final PersonalToolProperties properties;

    public PersonalToolProvider(PersonalToolRegistry registry,
                                PersonalToolDispatcher dispatcher,
                                ParamValidator paramValidator,
                                PersonalToolProperties properties) {
        this.registry = registry;
        this.dispatcher = dispatcher;
        this.paramValidator = paramValidator;
        this.properties = properties;
    }

    @Override
    public ToolProviderResult provideTools(ToolProviderRequest request) {
        Map<ToolSpecification, ToolExecutor> tools = new LinkedHashMap<>();
        Long userId = currentUserIdQuietly();
        if (userId == null) {
            return new ToolProviderResult(tools);
        }
        List<PersonalTool> enabled;
        try {
            enabled = registry.listEnabled(userId);
        } catch (RuntimeException e) {
            // 个人工具查询失败不能影响主对话：降级为无个人工具
            log.warn("加载个人工具失败，本轮不下发个人工具 userId={}: {}", userId, e.getMessage());
            return new ToolProviderResult(tools);
        }
        int limit = Math.max(1, properties.getMaxExposedTools());
        int count = 0;
        for (PersonalTool tool : enabled) {
            if (count >= limit) {
                break;
            }
            try {
                ToolSpecification specification = specification(tool);
                tools.put(specification,
                        (toolRequest, memoryId) -> dispatcher.execute(
                                userId, tool.getToolCode(), toolRequest.arguments()));
                count++;
            } catch (RuntimeException e) {
                // 单个工具配置损坏只跳过该工具
                log.warn("个人工具定义非法，已跳过 tool={}: {}", tool.getToolCode(), e.getMessage());
            }
        }
        return new ToolProviderResult(tools);
    }

    /** 把个人工具定义转换为 LangChain4j 工具规格（名称/描述/参数 JSON Schema） */
    private ToolSpecification specification(PersonalTool tool) {
        if (tool.getToolCode() == null || tool.getToolCode().isBlank()) {
            throw new BusinessException("工具编码为空");
        }
        List<ParamDefinition> definitions = paramValidator.parse(tool.getParamSchema());
        JsonObjectSchema.Builder parameters = JsonObjectSchema.builder();
        List<String> required = new ArrayList<>();
        for (ParamDefinition definition : definitions) {
            if (definition == null || definition.getName() == null || definition.getName().isBlank()) {
                continue;
            }
            parameters.addProperty(definition.getName(), element(definition));
            if (Boolean.TRUE.equals(definition.getRequired())) {
                required.add(definition.getName());
            }
        }
        if (!required.isEmpty()) {
            parameters.required(required);
        }
        parameters.additionalProperties(false);
        return ToolSpecification.builder()
                .name(tool.getToolCode())
                .description(description(tool))
                .parameters(parameters.build())
                .build();
    }

    /** 参数类型 → JSON Schema 元素 */
    private JsonSchemaElement element(ParamDefinition definition) {
        String description = definition.getDescription() == null ? "" : definition.getDescription();
        String type = definition.getType() == null ? "string" : definition.getType().toLowerCase(Locale.ROOT);
        switch (type) {
            case "integer":
                return JsonIntegerSchema.builder().description(description).build();
            case "number":
                return JsonNumberSchema.builder().description(description).build();
            case "boolean":
                return JsonBooleanSchema.builder().description(description).build();
            case "object":
                return JsonObjectSchema.builder().description(description).build();
            case "array":
                return JsonArraySchema.builder().description(description).build();
            case "string":
            default:
                return JsonStringSchema.builder().description(description).build();
        }
    }

    /** 工具描述：名称 + 用户描述 + 写操作提示 */
    private String description(PersonalTool tool) {
        StringBuilder builder = new StringBuilder();
        builder.append(tool.getToolName() == null || tool.getToolName().isBlank()
                ? tool.getToolCode() : tool.getToolName());
        if (tool.getDescription() != null && !tool.getDescription().isBlank()) {
            builder.append("：").append(tool.getDescription());
        }
        if (Integer.valueOf(1).equals(tool.getNeedConfirm())) {
            builder.append("（写操作，执行前需要用户确认）");
        }
        return builder.toString();
    }

    private Long currentUserIdQuietly() {
        try {
            return CurrentUserHolder.getUserId();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
