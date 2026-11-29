package com.recruit.mcp.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.mcp.config.McpServerProperties;
import com.recruit.mcp.model.McpTool;
import com.recruit.mcp.model.McpToolResult;
import org.springframework.stereotype.Component;

import java.lang.management.ManagementFactory;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 示例工具：返回当前 MCP 服务与运行环境的基本信息。
 * <p>
 * 无入参，适合作为客户端连通性验证的第一个工具。
 */
@Component
public class SystemInfoTool implements McpTool {

    private final McpServerProperties properties;
    private final ObjectMapper objectMapper;

    public SystemInfoTool(McpServerProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public String name() {
        return "system_info";
    }

    @Override
    public String description() {
        return "返回 MCP 服务的名称、版本、协议版本、Java 版本、操作系统与运行时长";
    }

    @Override
    public Map<String, Object> inputSchema() {
        // 无参数工具也必须声明 type=object，客户端据此生成调用表单
        return Map.of("type", "object", "properties", Map.of(), "additionalProperties", false);
    }

    @Override
    public McpToolResult call(Map<String, Object> arguments) {
        try {
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("name", properties.getName());
            info.put("version", properties.getVersion());
            info.put("protocolVersion", properties.getProtocolVersion());
            info.put("endpoint", properties.getEndpoint());
            info.put("javaVersion", System.getProperty("java.version"));
            info.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version"));
            info.put("uptimeMs", ManagementFactory.getRuntimeMXBean().getUptime());
            info.put("serverTime", OffsetDateTime.now().toString());
            return McpToolResult.ok(objectMapper.writeValueAsString(info));
        } catch (Exception e) {
            return McpToolResult.error("读取系统信息失败：" + e.getMessage());
        }
    }
}
