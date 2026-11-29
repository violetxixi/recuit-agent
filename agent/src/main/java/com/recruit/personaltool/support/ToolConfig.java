package com.recruit.personaltool.support;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.BusinessException;
import com.recruit.personaltool.entity.PersonalTool;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 个人工具配置读取工具类。
 * <p>
 * config_json 由前端提交、后端序列化，结构随工具类型不同；
 * 这里统一解析为 Map 并提供取值/取字符串的小工具，避免各处理器重复 try-catch。
 */
public final class ToolConfig {

    private ToolConfig() {
    }

    /** 解析工具配置；格式非法直接抛业务异常 */
    public static Map<String, Object> read(ObjectMapper objectMapper, PersonalTool tool) {
        if (tool == null || tool.getConfigJson() == null || tool.getConfigJson().isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> config = objectMapper.readValue(
                    tool.getConfigJson(), new TypeReference<Map<String, Object>>() { });
            return config == null ? new LinkedHashMap<>() : config;
        } catch (Exception e) {
            throw new BusinessException("工具配置 JSON 格式非法：" + e.getMessage());
        }
    }

    /** 取字符串配置，缺省返回 null */
    public static String text(Map<String, Object> config, String key) {
        return text(config, key, null);
    }

    /** 取字符串配置，缺省返回 fallback */
    public static String text(Map<String, Object> config, String key, String fallback) {
        Object value = config == null ? null : config.get(key);
        if (value == null) {
            return fallback;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? fallback : text;
    }

    /** 取 Map 配置（如 headers/query），非 Map 返回空 Map */
    public static Map<String, Object> map(Map<String, Object> config, String key) {
        Object value = config == null ? null : config.get(key);
        if (!(value instanceof Map<?, ?> raw)) {
            return new LinkedHashMap<>();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (entry.getKey() != null) {
                result.put(String.valueOf(entry.getKey()), entry.getValue());
            }
        }
        return result;
    }

    /** 取字符串列表配置（如 MCP 参数名列表），非列表返回空列表 */
    public static List<String> list(Map<String, Object> config, String key) {
        List<String> result = new ArrayList<>();
        Object value = config == null ? null : config.get(key);
        if (value instanceof List<?> items) {
            for (Object item : items) {
                if (item != null) {
                    result.add(String.valueOf(item));
                }
            }
        }
        return result;
    }
}
