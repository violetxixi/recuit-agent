package com.recruit.mcp.tools;

import com.recruit.mcp.model.McpTool;
import com.recruit.mcp.model.McpToolResult;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 示例工具：原样回显客户端传入的文本。
 * <p>
 * 用于验证 tools/call 的参数解析与结果返回链路，也方便客户端做冒烟测试。
 */
@Component
public class EchoTool implements McpTool {

    @Override
    public String name() {
        return "echo";
    }

    @Override
    public String description() {
        return "回显输入的文本，用于验证 MCP 工具调用链路";
    }

    @Override
    public Map<String, Object> inputSchema() {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("type", "string");
        message.put("description", "要回显的文本");

        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("message", message);

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.of("message"));
        schema.put("additionalProperties", false);
        return schema;
    }

    @Override
    public McpToolResult call(Map<String, Object> arguments) {
        Object message = arguments.get("message");
        if (message == null || String.valueOf(message).isBlank()) {
            return McpToolResult.error("参数 message 不能为空");
        }
        return McpToolResult.ok(String.valueOf(message));
    }
}
