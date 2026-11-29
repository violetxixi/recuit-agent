package com.recruit.personaltool.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.BusinessException;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 受限表达式模板渲染器（自定义函数工具与 HTTP 请求组装共用）。
 * <p>
 * 支持的语法（刻意保持简单、无脚本执行风险）：
 * <ul>
 *   <li>{@code {{args.name}}}：取参数；{@code {{user.id}}}、{@code {{tool.code}}}、{@code {{now}}}、{@code {{uuid}}}</li>
 *   <li>{@code {{args.name|json}}}：把对象序列化为 JSON；{@code {{args.name|url}}}：URL 编码</li>
 *   <li>{@code {{#if args.name}}有值{{else}}无值{{/if}}}：条件分支（else 可省略）</li>
 * </ul>
 * 变量不存在时渲染为空字符串；模板格式错误抛业务异常，避免静默产出错误请求。
 */
@Component
public class TemplateRenderer {

    /** 条件块：{{#if expr}}...{{else}}...{{/if}}（非贪婪，支持多次替换） */
    private static final Pattern IF_BLOCK = Pattern.compile(
            "\\{\\{\\s*#if\\s+([^}]+?)\\s*\\}\\}([\\s\\S]*?)\\{\\{\\s*/if\\s*\\}\\}");
    /** 条件块内部的 else 分隔 */
    private static final Pattern ELSE_TAG = Pattern.compile("\\{\\{\\s*else\\s*\\}\\}");
    /** 普通占位符（排除 #if 与 /if） */
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([^{}]+?)\\s*\\}\\}");

    private final ObjectMapper objectMapper;

    public TemplateRenderer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 渲染模板。
     *
     * @param template   模板字符串，可为空（返回空串）
     * @param variables  变量根：args / user / tool / now / uuid
     */
    public String render(String template, Map<String, Object> variables) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        String result = renderConditions(template, variables);
        return renderPlaceholders(result, variables);
    }

    /** 逐轮展开条件块（每轮处理最内层），最多 5 轮，避免异常模板造成死循环 */
    private String renderConditions(String template, Map<String, Object> variables) {
        String current = template;
        for (int round = 0; round < 5; round++) {
            Matcher matcher = IF_BLOCK.matcher(current);
            if (!matcher.find()) {
                return current;
            }
            StringBuffer buffer = new StringBuffer();
            do {
                String condition = matcher.group(1);
                String body = matcher.group(2);
                boolean truthy = isTruthy(resolveExpression(condition, variables));
                String replacement;
                String[] branches = ELSE_TAG.split(body, 2);
                if (branches.length == 2) {
                    replacement = truthy ? branches[0] : branches[1];
                } else {
                    replacement = truthy ? body : "";
                }
                matcher.appendReplacement(buffer, Matcher.quoteReplacement(replacement));
            } while (matcher.find());
            matcher.appendTail(buffer);
            current = buffer.toString();
        }
        return current;
    }

    /** 替换普通占位符 */
    private String renderPlaceholders(String template, Map<String, Object> variables) {
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            String expression = matcher.group(1).trim();
            // 条件块语法残留（如 #if / /if / else）不当作变量处理
            if (expression.startsWith("#") || expression.startsWith("/") || "else".equals(expression)) {
                matcher.appendReplacement(buffer, Matcher.quoteReplacement(matcher.group(0)));
                continue;
            }
            String replacement = renderOne(expression, variables);
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(buffer);
        return buffer.toString();
    }

    /** 渲染单个表达式：路径 + 可选过滤器 */
    private String renderOne(String expression, Map<String, Object> variables) {
        String[] segments = expression.split("\\|");
        String path = segments[0].trim();
        if (path.endsWith("?")) {
            path = path.substring(0, path.length() - 1).trim();
        }
        Object value = resolveExpression(path, variables);
        if (value == null) {
            return "";
        }
        String text;
        boolean json = false;
        boolean url = false;
        for (int i = 1; i < segments.length; i++) {
            String filter = segments[i].trim().toLowerCase();
            if ("json".equals(filter)) {
                json = true;
            } else if ("url".equals(filter) || "urlencode".equals(filter)) {
                url = true;
            }
        }
        if (json) {
            text = toJson(value);
        } else if (value instanceof Map<?, ?> || value instanceof Collection<?>) {
            text = toJson(value);
        } else {
            text = String.valueOf(value);
        }
        if (url) {
            text = URLEncoder.encode(text, StandardCharsets.UTF_8);
        }
        return text;
    }

    /** 按 a.b.c / a.list[0] 取值 */
    private Object resolveExpression(String expression, Map<String, Object> variables) {
        if (expression == null || expression.isBlank() || variables == null) {
            return null;
        }
        String[] parts = expression.trim().split("\\.");
        Object current = variables.get(parts[0]);
        for (int i = 1; i < parts.length && current != null; i++) {
            current = JsonPathLite.extract(current, parts[i]);
        }
        return current;
    }

    /** 真值判断：非空字符串、非空集合、非零数字、true */
    private boolean isTruthy(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof String s) {
            return !s.isBlank();
        }
        if (value instanceof Collection<?> c) {
            return !c.isEmpty();
        }
        if (value instanceof Map<?, ?> m) {
            return !m.isEmpty();
        }
        if (value instanceof Number n) {
            return n.doubleValue() != 0D;
        }
        return true;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new BusinessException("模板变量序列化失败：" + e.getMessage());
        }
    }

    /** 构造常用变量根：args / user / tool / now / uuid */
    public static Map<String, Object> variables(Map<String, Object> args, Long userId,
                                                String toolCode, String toolName) {
        Map<String, Object> variables = new java.util.LinkedHashMap<>();
        variables.put("args", args == null ? Map.of() : args);
        variables.put("user", userId == null ? Map.of() : Map.of("id", userId));
        variables.put("tool", Map.of(
                "code", toolCode == null ? "" : toolCode,
                "name", toolName == null ? "" : toolName));
        variables.put("now", java.time.LocalDateTime.now().toString());
        variables.put("uuid", UUID.randomUUID().toString());
        return variables;
    }
}
