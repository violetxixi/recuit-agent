package com.recruit.mcp.resources;

import com.recruit.mcp.config.McpServerProperties;
import com.recruit.mcp.model.McpResource;
import org.springframework.stereotype.Component;

/**
 * 示例资源：MCP 使用说明（text/markdown）。
 * <p>
 * 客户端（或模型）可以先读取该资源了解当前服务暴露了哪些工具与资源，再决定如何调用。
 */
@Component
public class GettingStartedResource implements McpResource {

    private final McpServerProperties properties;

    public GettingStartedResource(McpServerProperties properties) {
        this.properties = properties;
    }

    @Override
    public String uri() {
        return "mcp://server/getting-started";
    }

    @Override
    public String name() {
        return "MCP 使用说明";
    }

    @Override
    public String description() {
        return "当前 MCP 服务的连接方式与能力清单";
    }

    @Override
    public String mimeType() {
        return "text/markdown";
    }

    @Override
    public String read() {
        return """
                # %s

                传输方式：Streamable HTTP（JSON-RPC 2.0）
                端点：%s
                协议版本：%s

                ## 可用工具
                - system_info：查看服务与运行环境信息
                - echo：回显输入文本（冒烟测试）
                - current_time：查询指定时区的当前时间

                ## 可用资源
                - mcp://server/info：服务信息（JSON）
                - mcp://server/getting-started：本说明（Markdown）

                ## 调用流程
                1. POST initialize 初始化，并保存响应头 Mcp-Session-Id
                2. POST notifications/initialized（通知，无返回体）
                3. POST tools/list 或 resources/list 发现能力
                4. POST tools/call 或 resources/read 执行/读取
                """.formatted(properties.getName(), properties.getEndpoint(), properties.getProtocolVersion());
    }
}
