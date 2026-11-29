package com.recruit.personaltool.support;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.BusinessException;
import com.recruit.personaltool.dto.ParamDefinition;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 个人工具参数定义解析与运行时参数校验。
 * <p>
 * 职责：
 * <ul>
 *   <li>保存时校验参数定义是否合法（名称、类型、重复、数量）；</li>
 *   <li>调用时按定义做必填校验、默认值填充、类型转换；</li>
 *   <li>把 MCP 远端 inputSchema 转换为统一参数定义，供模型工具定义与测试表单复用。</li>
 * </ul>
 * 参数类型只支持 string / integer / number / boolean / object / array，
 * 与 LangChain4j JSON Schema 的映射在 {@code PersonalToolProvider} 中完成。
 */
@Component
public class ParamValidator {

    /** 支持的参数类型 */
    public static final Set<String> TYPES = Set.of(
            "string", "integer", "number", "boolean", "object", "array");

    /** 参数名：字母或下划线开头，最长 50 */
    private static final Pattern NAME_PATTERN = Pattern.compile("^[a-zA-Z_][a-zA-Z0-9_]{0,49}$");

    /** 单个工具最多参数个数：避免工具定义过长挤占模型上下文 */
    private static final int MAX_PARAMS = 30;

    private final ObjectMapper objectMapper;

    public ParamValidator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** 解析 param_schema（空串/null 返回空列表） */
    public List<ParamDefinition> parse(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<ParamDefinition> list = objectMapper.readValue(json, new TypeReference<List<ParamDefinition>>() { });
            return list == null ? new ArrayList<>() : list;
        } catch (Exception e) {
            throw new BusinessException("参数定义 JSON 格式非法：" + e.getMessage());
        }
    }

    /** 序列化参数定义；null 统一存空数组，避免库里出现 NULL 与空串两种状态 */
    public String write(List<ParamDefinition> definitions) {
        try {
            return objectMapper.writeValueAsString(definitions == null ? Collections.emptyList() : definitions);
        } catch (Exception e) {
            throw new BusinessException("参数定义序列化失败：" + e.getMessage());
        }
    }

    /** 保存前校验参数定义：名称合法、类型合法、不重复、数量上限 */
    public void validateDefinitions(List<ParamDefinition> definitions) {
        if (definitions == null || definitions.isEmpty()) {
            return;
        }
        if (definitions.size() > MAX_PARAMS) {
            throw new BusinessException("单个工具最多支持 " + MAX_PARAMS + " 个参数");
        }
        Set<String> names = new LinkedHashSet<>();
        for (ParamDefinition definition : definitions) {
            if (definition == null || definition.getName() == null || definition.getName().isBlank()) {
                throw new BusinessException("参数名不能为空");
            }
            String name = definition.getName().trim();
            if (!NAME_PATTERN.matcher(name).matches()) {
                throw new BusinessException("参数名不合法：" + name + "（需字母/下划线开头，仅含字母数字下划线）");
            }
            if (!names.add(name)) {
                throw new BusinessException("参数名重复：" + name);
            }
            definition.setName(name);
            String type = normalizeType(definition.getType());
            definition.setType(type);
            if (!TYPES.contains(type)) {
                throw new BusinessException("参数 " + name + " 的类型不支持：" + definition.getType());
            }
            if (definition.getRequired() == null) {
                definition.setRequired(false);
            }
        }
    }

    /**
     * 调用时校验并归一化参数。
     *
     * @param definitions 参数定义（可为空）
     * @param raw         模型/前端提交的原始参数（可为 null）
     * @return 归一化后的参数（包含默认值；额外参数原样保留，便于模板灵活使用）
     */
    public Map<String, Object> validate(List<ParamDefinition> definitions, Map<String, Object> raw) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (raw != null) {
            result.putAll(raw);
        }
        if (definitions == null || definitions.isEmpty()) {
            return result;
        }
        for (ParamDefinition definition : definitions) {
            String name = definition.getName();
            Object value = result.get(name);
            boolean missing = value == null || (value instanceof String s && s.isBlank());
            if (missing) {
                if (definition.getDefaultValue() != null) {
                    value = coerce(definition, definition.getDefaultValue());
                    result.put(name, value);
                    continue;
                }
                if (Boolean.TRUE.equals(definition.getRequired())) {
                    throw new BusinessException("缺少必填参数：" + name);
                }
                result.remove(name);
                continue;
            }
            result.put(name, coerce(definition, value));
        }
        return result;
    }

    /** 按类型转换；转换失败直接抛业务异常，避免把脏参数透传给外部接口 */
    private Object coerce(ParamDefinition definition, Object value) {
        String type = normalizeType(definition.getType());
        String name = definition.getName();
        try {
            switch (type) {
                case "integer":
                    if (value instanceof Number number) {
                        return number.longValue();
                    }
                    return Long.parseLong(String.valueOf(value).trim());
                case "number":
                    if (value instanceof Number number) {
                        return number.doubleValue();
                    }
                    return Double.parseDouble(String.valueOf(value).trim());
                case "boolean":
                    if (value instanceof Boolean bool) {
                        return bool;
                    }
                    String text = String.valueOf(value).trim().toLowerCase(Locale.ROOT);
                    if ("true".equals(text) || "1".equals(text)) {
                        return Boolean.TRUE;
                    }
                    if ("false".equals(text) || "0".equals(text)) {
                        return Boolean.FALSE;
                    }
                    throw new IllegalArgumentException("不是合法布尔值");
                case "object":
                    if (value instanceof Map<?, ?>) {
                        return value;
                    }
                    throw new IllegalArgumentException("应为 JSON 对象");
                case "array":
                    if (value instanceof List<?>) {
                        return value;
                    }
                    throw new IllegalArgumentException("应为 JSON 数组");
                case "string":
                default:
                    return String.valueOf(value);
            }
        } catch (RuntimeException e) {
            throw new BusinessException("参数 " + name + " 的值非法（期望 " + type + "）：" + value);
        }
    }

    /**
     * 把 MCP 远端 inputSchema（JSON Schema）转换为统一参数定义。
     * <p>
     * 只读取 properties.type / description 与 required 数组；解析失败返回空列表，
     * 让用户仍可手工补充参数定义。
     */
    public List<ParamDefinition> fromJsonSchema(String schemaJson) {
        List<ParamDefinition> definitions = new ArrayList<>();
        if (schemaJson == null || schemaJson.isBlank()) {
            return definitions;
        }
        try {
            Map<String, Object> schema = objectMapper.readValue(
                    schemaJson, new TypeReference<Map<String, Object>>() { });
            Object properties = schema.get("properties");
            if (!(properties instanceof Map<?, ?> props)) {
                return definitions;
            }
            Set<String> required = new LinkedHashSet<>();
            Object requiredNode = schema.get("required");
            if (requiredNode instanceof List<?> list) {
                for (Object item : list) {
                    if (item != null) {
                        required.add(String.valueOf(item));
                    }
                }
            }
            for (Map.Entry<?, ?> entry : props.entrySet()) {
                if (entry.getValue() == null || entry.getKey() == null) {
                    continue;
                }
                String name = String.valueOf(entry.getKey());
                // 远端 schema 的字段名可能不符合本系统参数命名规范，直接跳过，避免自动推导把工具"卡死"
                if (!NAME_PATTERN.matcher(name).matches()) {
                    continue;
                }
                Map<?, ?> property = entry.getValue() instanceof Map<?, ?> m ? m : null;
                ParamDefinition definition = new ParamDefinition();
                definition.setName(name);
                String type = property == null ? "string" : normalizeType(
                        property.get("type") == null ? "string" : String.valueOf(property.get("type")));
                definition.setType(TYPES.contains(type) ? type : "string");
                definition.setRequired(required.contains(name));
                if (property != null && property.get("description") != null) {
                    definition.setDescription(String.valueOf(property.get("description")));
                }
                if (property != null && property.get("default") != null) {
                    definition.setDefaultValue(property.get("default"));
                }
                definitions.add(definition);
            }
            return definitions;
        } catch (Exception e) {
            return definitions;
        }
    }

    /** 类型归一化：缺省 string；不认识的类型原样返回（由调用方决定是否报错） */
    private String normalizeType(String type) {
        if (type == null || type.isBlank()) {
            return "string";
        }
        return type.trim().toLowerCase(Locale.ROOT);
    }
}
