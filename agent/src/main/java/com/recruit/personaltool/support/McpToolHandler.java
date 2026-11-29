package com.recruit.personaltool.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.BusinessException;
import com.recruit.personaltool.entity.PersonalTool;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * MCP 工具处理器：调用已登记 MCP 服务器上的远端工具。
 * <p>
 * 配置结构（config_json）：
 * <pre>
 * {"serverId": 1, "remoteTool": "search_repositories"}
 * </pre>
 * 服务器归属、启用状态、远端工具是否存在均由调度层/服务层先行校验，
 * 处理器只负责通过 {@link McpJsonRpcClient} 发起 tools/call。
 */
@Component
public class McpToolHandler implements PersonalToolHandler {

    private final ObjectMapper objectMapper;
    private final McpJsonRpcClient client;

    public McpToolHandler(ObjectMapper objectMapper, McpJsonRpcClient client) {
        this.objectMapper = objectMapper;
        this.client = client;
    }

    @Override
    public String type() {
        return "MCP";
    }

    @Override
    public Object execute(PersonalToolExecution execution) {
        PersonalTool tool = execution.getTool();
        Map<String, Object> config = ToolConfig.read(objectMapper, tool);
        String remoteTool = ToolConfig.text(config, "remoteTool");
        if (remoteTool == null) {
            throw new BusinessException("MCP 工具未配置远端工具名");
        }
        McpServerConnection connection = execution.getMcpServer();
        if (connection == null) {
            throw new BusinessException("MCP 服务器不存在或未启用");
        }
        int timeout = tool.getTimeoutMs() == null ? 15000 : Math.max(1000, tool.getTimeoutMs());
        return client.callTool(connection, remoteTool, execution.getArgs(), timeout);
    }
}
