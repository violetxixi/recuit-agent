package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.common.crypto.AesCipher;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.common.security.SecurityUtils;
import com.recruit.common.util.MaskUtil;
import com.recruit.domain.dto.AgentDtos;
import com.recruit.domain.dto.McpDtos;
import com.recruit.domain.entity.AgentTool;
import com.recruit.domain.entity.McpServer;
import com.recruit.domain.entity.McpTool;
import com.recruit.domain.enums.RiskLevel;
import com.recruit.infra.mapper.AgentToolMapper;
import com.recruit.infra.mapper.McpServerMapper;
import com.recruit.infra.mapper.McpToolMapper;
import com.recruit.infra.mcp.McpClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * MCP Server 注册、健康检查、工具发现与授权。
 * 授权后的工具以 mcp.SERVER.TOOL 命名空间进入统一工具治理管线。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class McpServerService {

    private static final Set<String> SUPPORTED_TRANSPORTS = Set.of("HTTP", "SSE");
    private static final String EMPTY_SCHEMA = "{\"type\":\"object\",\"properties\":{}}";
    /** P0 单租户；所有 MCP 资产按 tenant_id 隔离，后续接入多租户仅需替换此取值。 */
    private static final Long TENANT_ID = 0L;

    private final McpServerMapper mcpServerMapper;
    private final McpToolMapper mcpToolMapper;
    private final AgentToolMapper agentToolMapper;
    private final AgentToolService agentToolService;
    private final McpClient mcpClient;
    private final AesCipher aesCipher;
    private final AuditService auditService;

    public List<McpDtos.ServerVO> list() {
        return mcpServerMapper.selectList(new LambdaQueryWrapper<McpServer>()
                        .eq(McpServer::getTenantId, TENANT_ID)
                        .eq(McpServer::getDelFlag, "0")
                        .orderByAsc(McpServer::getId))
                .stream()
                .map(this::toVo)
                .toList();
    }

    @Transactional
    public McpDtos.ServerVO save(McpDtos.ServerSaveRequest request) {
        String transport = request.transport() == null ? "HTTP" : request.transport().toUpperCase();
        if (!SUPPORTED_TRANSPORTS.contains(transport)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "P1 仅支持 HTTP/SSE 传输，STDIO 需独立沙箱");
        }
        if (!request.endpoint().startsWith("http://") && !request.endpoint().startsWith("https://")) {
            throw new BizException(ErrorCode.BAD_REQUEST, "MCP endpoint 必须以 http(s):// 开头");
        }
        McpServer existing = mcpServerMapper.selectOne(new LambdaQueryWrapper<McpServer>()
                .eq(McpServer::getTenantId, TENANT_ID)
                .eq(McpServer::getServerCode, request.serverCode())
                .eq(McpServer::getDelFlag, "0")
                .last("LIMIT 1"));
        boolean created = existing == null;
        McpServer server = created ? new McpServer() : existing;
        server.setServerCode(request.serverCode());
        server.setServerName(request.serverName());
        server.setTransport(transport);
        server.setEndpoint(request.endpoint());
        server.setAuthType(StringUtils.hasText(request.authType())
                ? request.authType().toUpperCase() : "NONE");
        if (StringUtils.hasText(request.credential())) {
            server.setCredentialEnc(aesCipher.encrypt(request.credential()));
        }
        server.setTimeoutMs(request.timeoutMs() == null ? 30000 : request.timeoutMs());
        server.setRetryMax(request.retryMax() == null ? 1 : request.retryMax());
        server.setEgressAllowlist(request.egressAllowlist());
        server.setStatus(StringUtils.hasText(request.status())
                ? request.status().toUpperCase() : "ENABLED");
        if (created) {
            server.setTenantId(TENANT_ID);
            server.setHealthStatus("UNKNOWN");
            server.setDelFlag("0");
            server.setCreateBy(SecurityUtils.userId());
            mcpServerMapper.insert(server);
        } else {
            server.setUpdateBy(SecurityUtils.userId());
            mcpServerMapper.updateById(server);
        }
        auditService.record("MCP_SERVER", created ? "CREATE" : "UPDATE", "MCP_SERVER",
                String.valueOf(server.getId()), "SUCCESS",
                Map.of("serverCode", server.getServerCode(), "endpoint", server.getEndpoint()), null);
        return toVo(server);
    }

    @Transactional
    public void remove(Long id) {
        McpServer server = require(id);
        server.setDelFlag("2");
        server.setDeletedSeq(id);
        mcpServerMapper.updateById(server);
        auditService.record("MCP_SERVER", "REMOVE", "MCP_SERVER", String.valueOf(id),
                "SUCCESS", Map.of("serverCode", server.getServerCode()), null);
    }

    public McpDtos.ServerVO health(Long id) {
        McpServer server = require(id);
        try {
            McpClient.Session session = mcpClient.initialize(server, aesCipher.decrypt(server.getCredentialEnc()));
            server.setHealthStatus("UP");
            server.setProtocolVersion(session.protocolVersion());
        } catch (Exception e) {
            log.warn("MCP 健康检查失败 {}: {}", server.getServerCode(), e.getMessage());
            server.setHealthStatus("DOWN");
        }
        server.setLastCheckTime(LocalDateTime.now());
        mcpServerMapper.updateById(server);
        return toVo(server);
    }

    @Transactional
    public McpDtos.DiscoverResult discover(Long id) {
        McpServer server = require(id);
        String credential = aesCipher.decrypt(server.getCredentialEnc());
        List<McpClient.McpToolDescriptor> toolDescriptors;
        List<McpClient.McpAssetDescriptor> resources;
        List<McpClient.McpAssetDescriptor> prompts;
        try {
            toolDescriptors = mcpClient.listTools(server, credential);
            resources = safeDiscover(() -> mcpClient.listResources(server, credential), "resources");
            prompts = safeDiscover(() -> mcpClient.listPrompts(server, credential), "prompts");
        } catch (Exception e) {
            server.setHealthStatus("DOWN");
            server.setLastCheckTime(LocalDateTime.now());
            mcpServerMapper.updateById(server);
            throw new BizException(ErrorCode.SERVICE_UNAVAILABLE, "MCP 资产发现失败: " + e.getMessage());
        }

        for (McpClient.McpToolDescriptor descriptor : toolDescriptors) {
            String schema = StringUtils.hasText(descriptor.inputSchema())
                    ? descriptor.inputSchema() : EMPTY_SCHEMA;
            upsertAsset(server, "TOOL", descriptor.name(),
                    "mcp." + server.getServerCode() + "." + descriptor.name(),
                    null, descriptor.description(), schema);
        }
        for (McpClient.McpAssetDescriptor descriptor : resources) {
            String code = "mcp." + server.getServerCode() + ".resource." + descriptor.name();
            upsertAsset(server, "RESOURCE", descriptor.name(), code,
                    descriptor.uri(), descriptor.description(), descriptor.schemaJson());
        }
        for (McpClient.McpAssetDescriptor descriptor : prompts) {
            String code = "mcp." + server.getServerCode() + ".prompt." + descriptor.name();
            upsertAsset(server, "PROMPT", descriptor.name(), code,
                    null, descriptor.description(), descriptor.schemaJson());
        }

        server.setHealthStatus("UP");
        server.setLastCheckTime(LocalDateTime.now());
        mcpServerMapper.updateById(server);
        int total = toolDescriptors.size() + resources.size() + prompts.size();
        auditService.record("MCP_SERVER", "DISCOVER", "MCP_SERVER", String.valueOf(id),
                "SUCCESS", Map.of("tools", toolDescriptors.size(), "resources", resources.size(),
                        "prompts", prompts.size()), null);
        return new McpDtos.DiscoverResult(toolDescriptors.size(), resources.size(), prompts.size(), total);
    }

    private List<McpClient.McpAssetDescriptor> safeDiscover(
            java.util.function.Supplier<List<McpClient.McpAssetDescriptor>> supplier, String type) {
        try {
            return supplier.get();
        } catch (Exception e) {
            log.info("MCP {} 发现不可用（忽略）: {}", type, e.getMessage());
            return List.of();
        }
    }

    private void upsertAsset(McpServer server, String assetType, String name, String code,
                             String resourceUri, String description, String schema) {
        McpTool asset = mcpToolMapper.selectOne(new LambdaQueryWrapper<McpTool>()
                .eq(McpTool::getNamespacedCode, code).last("LIMIT 1"));
        boolean created = asset == null;
        if (created) {
            asset = new McpTool();
            asset.setTenantId(TENANT_ID);
            asset.setServerId(server.getId());
            asset.setNamespacedCode(code);
            asset.setRiskLevel("RESOURCE".equals(assetType) || "PROMPT".equals(assetType) ? "L0" : "L1");
            asset.setAuthorized("0");
            asset.setStatus("DISCOVERED");
        }
        asset.setAssetType(assetType);
        asset.setToolName(name);
        asset.setResourceUri(resourceUri);
        asset.setPromptName("PROMPT".equals(assetType) ? name : null);
        asset.setDescription(description);
        String value = StringUtils.hasText(schema) ? schema : EMPTY_SCHEMA;
        asset.setParamSchema(value);
        asset.setSchemaHash(MaskUtil.sha256(value));
        asset.setLastDiscoverTime(LocalDateTime.now());
        if (created) {
            mcpToolMapper.insert(asset);
        } else {
            mcpToolMapper.updateById(asset);
        }
    }

    public List<McpDtos.ToolVO> tools(Long serverId) {
        return mcpToolMapper.selectList(new LambdaQueryWrapper<McpTool>()
                        .eq(McpTool::getTenantId, TENANT_ID)
                        .eq(serverId != null, McpTool::getServerId, serverId)
                        .eq(McpTool::getAssetType, "TOOL")
                        .orderByAsc(McpTool::getId))
                .stream()
                .map(this::toVo)
                .toList();
    }

    /**
     * 统一资产列表（TOOL/RESOURCE/PROMPT）。
     */
    public List<McpDtos.AssetVO> assets(Long serverId, String assetType) {
        String type = StringUtils.hasText(assetType) ? assetType.toUpperCase() : null;
        return mcpToolMapper.selectList(new LambdaQueryWrapper<McpTool>()
                        .eq(McpTool::getTenantId, TENANT_ID)
                        .eq(serverId != null, McpTool::getServerId, serverId)
                        .eq(type != null, McpTool::getAssetType, type)
                        .orderByAsc(McpTool::getId))
                .stream()
                .map(this::toAssetVo)
                .toList();
    }

    @Transactional
    public McpDtos.ToolVO authorize(Long toolId, McpDtos.AuthorizeRequest request) {
        McpTool tool = requireTool(toolId);
        RiskLevel risk = RiskLevel.of(StringUtils.hasText(request.riskLevel())
                ? request.riskLevel() : tool.getRiskLevel());
        String permission = StringUtils.hasText(request.requiredPermission())
                ? request.requiredPermission() : "recruit:agent:invoke";
        String policy = StringUtils.hasText(request.approvalPolicy())
                ? request.approvalPolicy()
                : (risk.needsDualApproval() ? "DUAL" : risk.needsApproval() ? "SINGLE" : "NONE");
        String schema = StringUtils.hasText(tool.getParamSchema()) ? tool.getParamSchema() : EMPTY_SCHEMA;
        if ("TOOL".equals(tool.getAssetType())) {
            AgentDtos.ToolVO saved = agentToolService.save(new AgentDtos.ToolSaveRequest(
                    tool.getNamespacedCode(), tool.getToolName(),
                    StringUtils.hasText(tool.getDescription()) ? tool.getDescription() : "MCP 工具",
                    "mcp", risk.name(), schema, permission, policy, "MCP"));
            agentToolService.publish(saved.id());
        }
        tool.setAuthorized("1");
        tool.setStatus("AUTHORIZED");
        tool.setRiskLevel(risk.name());
        mcpToolMapper.updateById(tool);
        auditService.record("MCP_TOOL", "AUTHORIZE", "MCP_TOOL", tool.getNamespacedCode(),
                "SUCCESS", Map.of("riskLevel", risk.name(), "permission", permission,
                        "assetType", tool.getAssetType()), null);
        return toVo(tool);
    }

    @Transactional
    public McpDtos.ToolVO offline(Long toolId) {
        McpTool tool = requireTool(toolId);
        tool.setAuthorized("0");
        tool.setStatus("DISABLED");
        mcpToolMapper.updateById(tool);
        if ("TOOL".equals(tool.getAssetType())) {
            List<AgentTool> publishedTools = agentToolMapper.selectList(new LambdaQueryWrapper<AgentTool>()
                    .eq(AgentTool::getToolCode, tool.getNamespacedCode())
                    .eq(AgentTool::getStatus, "PUBLISHED")
                    .eq(AgentTool::getDelFlag, "0"));
            for (AgentTool agentTool : publishedTools) {
                agentToolService.offline(agentTool.getId());
            }
        }
        auditService.record("MCP_TOOL", "OFFLINE", "MCP_TOOL", tool.getNamespacedCode(),
                "SUCCESS", null, null);
        return toVo(tool);
    }

    public McpServer require(Long id) {
        McpServer server = mcpServerMapper.selectById(id);
        if (server == null || !"0".equals(server.getDelFlag())
                || !TENANT_ID.equals(server.getTenantId())) {
            throw new BizException(ErrorCode.NOT_FOUND, "MCP Server 不存在");
        }
        return server;
    }

    private McpTool requireTool(Long id) {
        McpTool tool = mcpToolMapper.selectById(id);
        if (tool == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "MCP 工具不存在");
        }
        return tool;
    }

    private McpDtos.ServerVO toVo(McpServer server) {
        Long count = mcpToolMapper.selectCount(new LambdaQueryWrapper<McpTool>()
                .eq(McpTool::getServerId, server.getId()));
        return new McpDtos.ServerVO(server.getId(), server.getServerCode(), server.getServerName(),
                server.getTransport(), server.getEndpoint(), server.getAuthType(),
                server.getHealthStatus(), server.getStatus(), server.getProtocolVersion(),
                server.getLastCheckTime(), server.getTimeoutMs(), count == null ? 0 : count);
    }

    private McpDtos.ToolVO toVo(McpTool tool) {
        return new McpDtos.ToolVO(tool.getId(), tool.getServerId(), tool.getToolName(),
                tool.getNamespacedCode(), tool.getDescription(), tool.getRiskLevel(),
                tool.getAuthorized(), tool.getStatus(), tool.getParamSchema(),
                tool.getLastDiscoverTime());
    }

    private McpDtos.AssetVO toAssetVo(McpTool tool) {
        return new McpDtos.AssetVO(tool.getId(), tool.getServerId(), tool.getAssetType(),
                tool.getToolName(), tool.getNamespacedCode(), tool.getResourceUri(),
                tool.getDescription(), tool.getRiskLevel(), tool.getAuthorized(), tool.getStatus(),
                tool.getParamSchema(), tool.getLastDiscoverTime());
    }
}
