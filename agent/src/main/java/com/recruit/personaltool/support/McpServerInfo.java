package com.recruit.personaltool.support;

/**
 * MCP initialize 返回的服务器信息。
 *
 * @param name            服务器名称
 * @param version         服务器版本
 * @param protocolVersion 协商后的协议版本
 */
public record McpServerInfo(String name, String version, String protocolVersion) {
}
