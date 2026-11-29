package com.recruit.personaltool.support;

/**
 * MCP 服务器连接信息（敏感字段已解密，仅在内存中短暂持有）。
 *
 * @param serverId   服务器 id
 * @param endpointUrl Streamable HTTP 端点
 * @param authType   NONE / BEARER / API_KEY
 * @param authHeader API_KEY 模式下的请求头名
 * @param secret     解密后的凭据（可能为空）
 */
public record McpServerConnection(Long serverId,
                                  String endpointUrl,
                                  String authType,
                                  String authHeader,
                                  String secret) {
}
