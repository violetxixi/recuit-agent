package com.recruit.mcp.tools;

import com.recruit.mcp.model.McpTool;
import com.recruit.mcp.model.McpToolResult;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 示例工具：返回指定时区的当前时间。
 * <p>
 * 演示"可选参数 + 参数校验失败返回 isError 工具结果"的写法。
 */
@Component
public class CurrentTimeTool implements McpTool {

    @Override
    public String name() {
        return "current_time";
    }

    @Override
    public String description() {
        return "返回当前时间，可选传入 IANA 时区（如 Asia/Shanghai），默认使用服务器时区";
    }

    @Override
    public Map<String, Object> inputSchema() {
        Map<String, Object> timezone = new LinkedHashMap<>();
        timezone.put("type", "string");
        timezone.put("description", "IANA 时区，例如 Asia/Shanghai");
        timezone.put("examples", java.util.List.of("Asia/Shanghai", "UTC"));

        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("timezone", timezone);

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("additionalProperties", false);
        return schema;
    }

    @Override
    public McpToolResult call(Map<String, Object> arguments) {
        ZoneId zone = ZoneId.systemDefault();
        Object timezone = arguments.get("timezone");
        if (timezone != null && !String.valueOf(timezone).isBlank()) {
            try {
                zone = ZoneId.of(String.valueOf(timezone));
            } catch (Exception e) {
                return McpToolResult.error("非法时区：" + timezone);
            }
        }
        return McpToolResult.ok(ZonedDateTime.now(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
    }
}
