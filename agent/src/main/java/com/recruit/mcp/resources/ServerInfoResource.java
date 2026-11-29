package com.recruit.mcp.resources;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.mcp.config.McpServerProperties;
import com.recruit.mcp.model.McpResource;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 示例资源：服务信息快照（application/json）。
 * <p>
 * 与 system_info 工具的区别：资源是静态 URI 的只读上下文，客户端可主动读取；
 * 工具则用于执行动作/查询参数化数据。
 */
@Component
public class ServerInfoResource implements McpResource {

    private final McpServerProperties properties;
    private final ObjectMapper objectMapper;

    public ServerInfoResource(McpServerProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public String uri() {
        return "mcp://server/info";
    }

    @Override
    public String name() {
        return "服务信息";
    }

    @Override
    public String description() {
        return "MCP 服务的名称、版本、协议版本与端点地址";
    }

    @Override
    public String mimeType() {
        return "application/json";
    }

    @Override
    public String read() {
        try {
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("name", properties.getName());
            info.put("version", properties.getVersion());
            info.put("protocolVersion", properties.getProtocolVersion());
            info.put("endpoint", properties.getEndpoint());
            // P4 收口：让客户端/模型明确这是协议实验，不承载业务工具
            info.put("experimental", true);
            info.put("capabilityScope", "protocol-demo");
            info.put("note", "仅 echo / 当前时间 / 服务信息；业务 Agent 工具请使用 /recruit/llm 聊天接口");
            info.put("readAt", OffsetDateTime.now().toString());
            return objectMapper.writeValueAsString(info);
        } catch (Exception e) {
            throw new IllegalStateException("读取服务信息资源失败", e);
        }
    }
}
