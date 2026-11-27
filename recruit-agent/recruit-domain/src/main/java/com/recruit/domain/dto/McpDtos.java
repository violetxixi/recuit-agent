package com.recruit.domain.dto;

import jakarta.validation.constraints.NotBlank;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * MCP Server 与工具 DTO。
 */
public final class McpDtos {

    private McpDtos() {
    }

    public record ServerVO(Long id, String serverCode, String serverName, String transport,
                           String endpoint, String authType, String healthStatus, String status,
                           String protocolVersion, LocalDateTime lastCheckTime, Integer timeoutMs,
                           long toolCount) {
    }

    public record ServerSaveRequest(@NotBlank String serverCode, @NotBlank String serverName,
                                    @NotBlank String transport, @NotBlank String endpoint,
                                    String authType, String credential, Integer timeoutMs,
                                    Integer retryMax, String egressAllowlist, String status) {
    }

    public record ToolVO(Long id, Long serverId, String toolName, String namespacedCode,
                         String description, String riskLevel, String authorized, String status,
                         String paramSchema, LocalDateTime lastDiscoverTime) {
    }

    public record AuthorizeRequest(String riskLevel, String requiredPermission, String approvalPolicy) {
    }

    /**
     * MCP 资产（工具/资源/提示词）统一视图。
     */
    public record AssetVO(Long id, Long serverId, String assetType, String name,
                          String namespacedCode, String resourceUri, String description,
                          String riskLevel, String authorized, String status,
                          String paramSchema, LocalDateTime lastDiscoverTime) {
    }

    public record CallRequest(Map<String, Object> arguments) {
    }

    public record CallResult(Object result, boolean error, long elapsedMs) {
    }

    public record DiscoverResult(int tools, int resources, int prompts, int total) {
    }
}
