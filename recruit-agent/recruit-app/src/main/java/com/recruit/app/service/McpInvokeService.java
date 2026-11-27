package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.common.crypto.AesCipher;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.domain.entity.McpServer;
import com.recruit.domain.entity.McpTool;
import com.recruit.infra.mcp.McpClient;
import com.recruit.infra.mapper.McpServerMapper;
import com.recruit.infra.mapper.McpToolMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MCP 工具调用：授权校验 + 熔断 + 统一结果结构。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class McpInvokeService {

    private static final int FAIL_WINDOW_MS = 60_000;
    private static final int FAIL_THRESHOLD = 3;
    private static final int OPEN_MS = 60_000;

    private final McpToolMapper mcpToolMapper;
    private final McpServerMapper mcpServerMapper;
    private final McpClient mcpClient;
    private final AesCipher aesCipher;
    private final AuditService auditService;

    private final Map<Long, Deque<Long>> failures = new ConcurrentHashMap<>();
    private final Map<Long, Long> openUntil = new ConcurrentHashMap<>();

    public Object call(String toolCode, Map<String, Object> arguments) {
        McpTool tool = mcpToolMapper.selectOne(new LambdaQueryWrapper<McpTool>()
                .eq(McpTool::getTenantId, 0L)
                .eq(McpTool::getNamespacedCode, toolCode)
                .eq(McpTool::getAuthorized, "1")
                .last("LIMIT 1"));
        if (tool == null) {
            throw new BizException(ErrorCode.RECRUIT_TOOL_NOT_FOUND, "MCP 工具未授权或不存在: " + toolCode);
        }
        McpServer server = mcpServerMapper.selectById(tool.getServerId());
        if (server == null || !"0".equals(server.getDelFlag())) {
            throw new BizException(ErrorCode.SERVICE_UNAVAILABLE, "MCP Server 不存在");
        }
        if (!"ENABLED".equals(server.getStatus())) {
            throw new BizException(ErrorCode.SERVICE_UNAVAILABLE, "MCP Server 已停用");
        }
        if (isOpen(server.getId())) {
            throw new BizException(ErrorCode.SERVICE_UNAVAILABLE, "MCP Server 熔断中，请稍后再试");
        }
        String credential = aesCipher.decrypt(server.getCredentialEnc());
        try {
            McpClient.McpCallResult result = mcpClient.callTool(server, credential, tool.getToolName(),
                    arguments == null ? Map.of() : arguments);
            recordSuccess(server.getId());
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("tool", toolCode);
            payload.put("isError", result.error());
            payload.put("elapsedMs", result.elapsedMs());
            payload.put("content", result.result());
            if (result.errorMessage() != null) {
                payload.put("error", result.errorMessage());
            }
            auditService.record("MCP_INVOKE", "CALL", "MCP_TOOL", toolCode, "SUCCESS",
                    Map.of("server", server.getServerCode()), null);
            return payload;
        } catch (Exception e) {
            recordFailure(server.getId());
            auditService.record("MCP_INVOKE", "CALL", "MCP_TOOL", toolCode, "FAILED",
                    Map.of("server", server.getServerCode()), e.getMessage());
            throw new BizException(ErrorCode.SERVICE_UNAVAILABLE, "MCP 调用失败: " + e.getMessage());
        }
    }

    private void recordSuccess(Long serverId) {
        failures.remove(serverId);
        openUntil.remove(serverId);
    }

    private void recordFailure(Long serverId) {
        long now = System.currentTimeMillis();
        Deque<Long> window = failures.computeIfAbsent(serverId, k -> new ArrayDeque<>());
        synchronized (window) {
            window.addLast(now);
            while (!window.isEmpty() && now - window.peekFirst() > FAIL_WINDOW_MS) {
                window.pollFirst();
            }
            if (window.size() >= FAIL_THRESHOLD) {
                openUntil.put(serverId, now + OPEN_MS);
                log.warn("MCP Server {} 连续失败，熔断 {}s", serverId, OPEN_MS / 1000);
                window.clear();
            }
        }
    }

    private boolean isOpen(Long serverId) {
        Long until = openUntil.get(serverId);
        if (until == null) {
            return false;
        }
        if (until < System.currentTimeMillis()) {
            openUntil.remove(serverId);
            return false;
        }
        return true;
    }
}
