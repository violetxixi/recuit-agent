package com.recruit.personaltool.support;

/**
 * MCP 远端工具定义（来自 tools/list）。
 *
 * @param name        远端工具名（tools/call 使用）
 * @param description 描述
 * @param inputSchema 输入参数 JSON Schema（原样字符串，可能为空）
 */
public record McpToolDefinition(String name, String description, String inputSchema) {
}
