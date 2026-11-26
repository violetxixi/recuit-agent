package com.recruit.infra.mcp;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * MCP 客户端（P1 预留）。
 * P0 仅提供契约：未启用的 Server 返回 empty，工具置 UNAVAILABLE，不影响主链路。
 * 实现要点见 SSD 第 9 章：initialize → tools/list → tools/call，命名空间 mcp.<serverCode>.<toolName>。
 */
@Slf4j
@Component
public class McpClient {

    public List<Map<String, Object>> listTools(String endpoint, String credential) {
        log.info("MCP listTools 未启用（P1）: {}", endpoint);
        return List.of();
    }

    public Optional<Object> callTool(String endpoint, String credential, String toolName, Map<String, Object> arguments) {
        log.warn("MCP 工具调用未启用（P1）: {} -> {}", endpoint, toolName);
        return Optional.empty();
    }
}
