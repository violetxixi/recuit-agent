package com.recruit.personaltool.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 轻量 JSONPath 提取器（无第三方依赖）。
 * <p>
 * 仅支持个人工具配置中常用的两种路径写法：
 * <ul>
 *   <li>{@code $.data.items[0].name}</li>
 *   <li>{@code data.list[2].title}（可省略开头的 $）</li>
 * </ul>
 * 不支持通配符、过滤表达式等复杂语法；路径不存在时返回 null（而不是抛异常），
 * 便于响应解析失败时降级为原始文本。
 */
public final class JsonPathLite {

    private JsonPathLite() {
    }

    /**
     * 按路径从 JSON 结构中提取值。
     *
     * @param root 已解析的 JSON（Map/List/基本类型）
     * @param path 路径，如 {@code $.data.items[0].name}
     * @return 命中的值；路径为空返回 root；不存在返回 null
     */
    public static Object extract(Object root, String path) {
        if (path == null || path.isBlank()) {
            return root;
        }
        List<Object> tokens = tokenize(path);
        Object current = root;
        for (Object token : tokens) {
            if (current == null) {
                return null;
            }
            if (token instanceof Integer index) {
                if (!(current instanceof List<?> list)) {
                    return null;
                }
                if (index < 0 || index >= list.size()) {
                    return null;
                }
                current = list.get(index);
            } else {
                if (!(current instanceof Map<?, ?> map)) {
                    return null;
                }
                current = map.get(token.toString());
            }
        }
        return current;
    }

    /** 将路径拆成字段名与数组下标两类 token */
    private static List<Object> tokenize(String path) {
        String p = path.trim();
        if (p.startsWith("$")) {
            p = p.substring(1);
        }
        List<Object> tokens = new ArrayList<>();
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < p.length(); i++) {
            char c = p.charAt(i);
            if (c == '.') {
                if (name.length() > 0) {
                    tokens.add(name.toString());
                    name.setLength(0);
                }
            } else if (c == '[') {
                if (name.length() > 0) {
                    tokens.add(name.toString());
                    name.setLength(0);
                }
                int end = p.indexOf(']', i);
                if (end < 0) {
                    return tokens;
                }
                String index = p.substring(i + 1, end).trim();
                try {
                    tokens.add(Integer.parseInt(index));
                } catch (NumberFormatException ignore) {
                    // 非数字下标（如 ['key']）不在支持范围内，直接忽略
                }
                i = end;
            } else {
                name.append(c);
            }
        }
        if (name.length() > 0) {
            tokens.add(name.toString());
        }
        return tokens;
    }
}
