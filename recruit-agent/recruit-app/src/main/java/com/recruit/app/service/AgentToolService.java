package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.common.security.LoginUser;
import com.recruit.common.security.SecurityUtils;
import com.recruit.domain.dto.AgentDtos;
import com.recruit.domain.entity.AgentTool;
import com.recruit.domain.enums.RiskLevel;
import com.recruit.infra.mapper.AgentToolMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * 工具注册与发布管理：Schema 校验、版本递增、上下线。
 */
@Service
@RequiredArgsConstructor
public class AgentToolService {

    private static final Set<String> FORBIDDEN_FIELDS = Set.of("password", "credential", "token", "sql", "url");

    private final AgentToolMapper agentToolMapper;
    private final AuditService auditService;

    public List<AgentDtos.ToolVO> list(String status) {
        LoginUser user = SecurityUtils.currentUser().orElse(null);
        return agentToolMapper.selectList(new LambdaQueryWrapper<AgentTool>()
                        .eq(AgentTool::getDelFlag, "0")
                        .eq(StringUtils.hasText(status), AgentTool::getStatus, status)
                        .orderByAsc(AgentTool::getId))
                .stream()
                .filter(tool -> user == null || visible(tool, user))
                .map(this::toVo)
                .toList();
    }

    public List<AgentDtos.ToolVO> published() {
        return list("PUBLISHED");
    }

    @Transactional
    public AgentDtos.ToolVO save(AgentDtos.ToolSaveRequest request) {
        validateSchema(request.paramSchema());
        RiskLevel risk = RiskLevel.of(request.riskLevel());
        String policy = StringUtils.hasText(request.approvalPolicy())
                ? request.approvalPolicy()
                : defaultPolicy(risk);
        AgentTool existing = agentToolMapper.selectOne(new LambdaQueryWrapper<AgentTool>()
                .eq(AgentTool::getToolCode, request.toolCode())
                .eq(AgentTool::getDelFlag, "0")
                .last("LIMIT 1"));
        AgentTool tool = existing == null ? new AgentTool() : existing;
        tool.setToolCode(request.toolCode());
        tool.setToolName(request.toolName());
        tool.setDescription(request.description());
        tool.setModule(request.module());
        tool.setToolType(StringUtils.hasText(request.toolType())
                ? request.toolType().toUpperCase()
                : (StringUtils.hasText(tool.getToolType()) ? tool.getToolType() : "BUILTIN"));
        tool.setRiskLevel(risk.name());
        tool.setParamSchema(request.paramSchema());
        tool.setRequiredPermission(request.requiredPermission());
        tool.setApprovalPolicy(policy);
        tool.setRateLimitPerMin(tool.getRateLimitPerMin() == null || tool.getRateLimitPerMin() <= 0
                ? risk.getPerMinute() : tool.getRateLimitPerMin());
        tool.setDailyQuota(tool.getDailyQuota() == null || tool.getDailyQuota() <= 0
                ? risk.getDailyQuota() : tool.getDailyQuota());
        tool.setApprovalTimeoutHours(tool.getApprovalTimeoutHours() == null ? 24 : tool.getApprovalTimeoutHours());
        tool.setTimeoutMs(tool.getTimeoutMs() == null ? 30000 : tool.getTimeoutMs());
        tool.setVersion(existing == null ? 1 : Math.max(1, tool.getVersion()) + 1);
        tool.setStatus("DRAFT");
        tool.setDelFlag("0");
        if (existing == null) {
            agentToolMapper.insert(tool);
        } else {
            agentToolMapper.updateById(tool);
        }
        return toVo(tool);
    }

    @Transactional
    public AgentDtos.ToolVO publish(Long id) {
        AgentTool tool = requireTool(id);
        validateSchema(tool.getParamSchema());
        tool.setStatus("PUBLISHED");
        tool.setPublishedTime(LocalDateTime.now());
        agentToolMapper.updateById(tool);
        auditService.record("TOOL_PUBLISH", "PUBLISH", "AGENT_TOOL", String.valueOf(id),
                "SUCCESS", java.util.Map.of("version", tool.getVersion()), null);
        return toVo(tool);
    }

    @Transactional
    public AgentDtos.ToolVO offline(Long id) {
        AgentTool tool = requireTool(id);
        tool.setStatus("OFFLINE");
        agentToolMapper.updateById(tool);
        auditService.record("TOOL_PUBLISH", "OFFLINE", "AGENT_TOOL", String.valueOf(id), "SUCCESS", null, null);
        return toVo(tool);
    }

    public AgentTool requirePublished(String toolCode) {
        AgentTool tool = agentToolMapper.selectOne(new LambdaQueryWrapper<AgentTool>()
                .eq(AgentTool::getToolCode, toolCode)
                .eq(AgentTool::getDelFlag, "0")
                .orderByDesc(AgentTool::getVersion)
                .last("LIMIT 1"));
        if (tool == null) {
            throw new BizException(ErrorCode.RECRUIT_TOOL_NOT_FOUND);
        }
        if (!"PUBLISHED".equals(tool.getStatus())) {
            throw new BizException(ErrorCode.RECRUIT_TOOL_NOT_PUBLISHED);
        }
        return tool;
    }

    public AgentTool requireTool(Long id) {
        AgentTool tool = agentToolMapper.selectById(id);
        if (tool == null || !"0".equals(tool.getDelFlag())) {
            throw new BizException(ErrorCode.RECRUIT_TOOL_NOT_FOUND);
        }
        return tool;
    }

    public boolean visible(AgentTool tool, LoginUser user) {
        if (StringUtils.hasText(tool.getRequiredPermission())
                && !user.getPermissions().contains(tool.getRequiredPermission())) {
            return false;
        }
        if (StringUtils.hasText(tool.getAllowedRoles())) {
            List<String> roles = Arrays.asList(tool.getAllowedRoles().split(","));
            return user.getRoles().stream().anyMatch(roles::contains);
        }
        return true;
    }

    public AgentDtos.ToolVO toVo(AgentTool tool) {
        return new AgentDtos.ToolVO(tool.getId(), tool.getToolCode(), tool.getToolName(), tool.getDescription(),
                tool.getModule(), tool.getRiskLevel(), tool.getApprovalPolicy(), tool.getStatus(),
                tool.getVersion(), tool.getParamSchema(), tool.getRequiredPermission());
    }

    private String defaultPolicy(RiskLevel risk) {
        if (risk.needsDualApproval()) {
            return "DUAL";
        }
        return risk.needsApproval() ? "SINGLE" : "NONE";
    }

    /**
     * P0 精简 Schema 校验：敏感字段黑名单 + 结构合法性。
     */
    private void validateSchema(String schema) {
        if (!StringUtils.hasText(schema)) {
            return;
        }
        String lower = schema.toLowerCase();
        for (String forbidden : FORBIDDEN_FIELDS) {
            if (lower.contains("\"" + forbidden + "\"")) {
                throw new BizException(ErrorCode.RECRUIT_TOOL_SCHEMA_INVALID,
                        "Schema 中不允许出现敏感字段: " + forbidden);
            }
        }
        if (!lower.contains("\"type\"")) {
            throw new BizException(ErrorCode.RECRUIT_TOOL_SCHEMA_INVALID, "Schema 缺少 type 定义");
        }
    }
}
