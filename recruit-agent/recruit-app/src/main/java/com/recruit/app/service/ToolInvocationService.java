package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.app.event.ApprovalRequestedEvent;
import com.recruit.common.api.PageResult;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.common.security.LoginUser;
import com.recruit.common.security.SecurityUtils;
import com.recruit.common.util.IdGen;
import com.recruit.common.util.JsonUtil;
import com.recruit.common.util.MaskUtil;
import com.recruit.domain.dto.AgentDtos;
import com.recruit.domain.dto.InvitationDtos;
import com.recruit.domain.dto.MatchDtos;
import com.recruit.domain.dto.MailDtos;
import com.recruit.domain.entity.AgentTool;
import com.recruit.domain.entity.Candidate;
import com.recruit.domain.entity.Resume;
import com.recruit.domain.entity.Task;
import com.recruit.domain.entity.ToolInvocation;
import com.recruit.domain.enums.RiskLevel;
import com.recruit.infra.mapper.CandidateMapper;
import com.recruit.infra.mapper.ResumeMapper;
import com.recruit.infra.mapper.TaskMapper;
import com.recruit.infra.mapper.ToolInvocationMapper;
import com.recruit.infra.redis.RateLimiter;
import com.recruit.infra.sandbox.SandboxExecutor;
import com.recruit.infra.sandbox.SandboxRequest;
import com.recruit.infra.sandbox.SandboxResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Agent 工具统一治理管线（SSD 8.3）：
 * 可见性 → 参数校验/脱敏 → 风险复判 → 审批 → 限流 → 幂等 → 执行 → 截断 → 审计。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ToolInvocationService {

    private static final Set<String> SENSITIVE_KEYS = Set.of("password", "credential", "token", "secret");
    private static final int MAX_RESULT_BYTES = 64 * 1024;
    private static final String STATUS_WAIT_APPROVAL = "WAIT_APPROVAL";
    private static final String STATUS_APPROVED = "APPROVED";
    private static final String STATUS_REJECTED = "REJECTED";
    private static final String STATUS_EXPIRED = "EXPIRED";
    private static final String STATUS_RUNNING = "RUNNING";
    private static final String STATUS_SUCCESS = "SUCCESS";
    private static final String STATUS_FAILED = "FAILED";

    private final AgentToolService agentToolService;
    private final ToolInvocationMapper invocationMapper;
    private final CandidateMapper candidateMapper;
    private final ResumeMapper resumeMapper;
    private final TaskMapper taskMapper;
    private final MailMessageService mailMessageService;
    private final ResumeParseService resumeParseService;
    private final MatchService matchService;
    private final DataScopeService dataScopeService;
    private final InvitationService invitationService;
    private final RateLimiter rateLimiter;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;
    private final McpInvokeService mcpInvokeService;
    private final RecruitMetrics recruitMetrics;
    private final SandboxExecutor sandboxExecutor;

    public AgentDtos.InvokeResult invoke(AgentDtos.InvokeRequest request) {
        LoginUser user = SecurityUtils.requireUser();
        AgentTool tool = agentToolService.requirePublished(request.toolCode());
        if (!agentToolService.visible(tool, user)) {
            auditService.record("TOOL_DENIED", "INVOKE", "AGENT_TOOL", tool.getToolCode(),
                    "DENIED", request.params(), "权限不足");
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        Map<String, Object> params = request.params() == null ? Map.of() : request.params();
        validateParams(tool, params);

        RiskLevel risk = evaluateRisk(tool, params);
        String masked = JsonUtil.safeJson(mask(params));
        String idempotencyKey = request.idempotencyKey();

        if (risk.needsApproval()) {
            ToolInvocation existing = findIdempotent(user, tool, idempotencyKey, STATUS_WAIT_APPROVAL);
            if (existing != null) {
                return new AgentDtos.InvokeResult(existing.getId(), existing.getStatus(), existing.getRiskLevel(),
                        null, "已有待审批调用", formatDeadline(existing.getApprovalDeadline()));
            }
            ToolInvocation invocation = newInvocation(tool, user, masked, params, idempotencyKey, risk);
            int timeoutHours = tool.getApprovalTimeoutHours() == null ? 24 : tool.getApprovalTimeoutHours();
            invocation.setStatus(STATUS_WAIT_APPROVAL);
            invocation.setApprovalCount(0);
            invocation.setApprovalDeadline(LocalDateTime.now().plusHours(timeoutHours));
            invocationMapper.insert(invocation);
            eventPublisher.publishEvent(new ApprovalRequestedEvent("TOOL", invocation.getId(),
                    "工具调用审批：" + tool.getToolName(), risk.name(),
                    risk.needsDualApproval() ? "DUAL" : "SINGLE", user.getUserId(),
                    invocation.getApprovalDeadline()));
            auditService.record("TOOL_INVOKE", "INVOKE", "AGENT_TOOL", tool.getToolCode(),
                    STATUS_WAIT_APPROVAL, params, null);
            return new AgentDtos.InvokeResult(invocation.getId(), STATUS_WAIT_APPROVAL, risk.name(),
                    null, "该操作需要审批", formatDeadline(invocation.getApprovalDeadline()));
        }
        return executeNow(tool, user, masked, params, idempotencyKey, risk);
    }

    public AgentDtos.InvokeResult approve(Long id, AgentDtos.ApprovalRequest request) {
        ToolInvocation invocation = requireInvocation(id);
        LoginUser user = SecurityUtils.requireUser();
        if (!STATUS_WAIT_APPROVAL.equals(invocation.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "当前调用不处于待审批状态");
        }
        if (user.getUserId().equals(invocation.getInvokerId())) {
            throw new BizException(ErrorCode.RECRUIT_TOOL_APPROVER_SELF);
        }
        if (invocation.getApprovalDeadline() != null
                && invocation.getApprovalDeadline().isBefore(LocalDateTime.now())) {
            invocation.setStatus(STATUS_EXPIRED);
            invocationMapper.updateById(invocation);
            throw new BizException(ErrorCode.CONFLICT, "审批已超时");
        }
        boolean approved = "APPROVE".equalsIgnoreCase(request.action());
        if (!approved && !"REJECT".equalsIgnoreCase(request.action())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "审批动作仅支持 APPROVE/REJECT");
        }
        RiskLevel risk = RiskLevel.of(invocation.getRiskLevel());
        if (!approved) {
            invocation.setStatus(STATUS_REJECTED);
            invocation.setApprovalComment(request.comment());
            invocationMapper.updateById(invocation);
            auditService.record("TOOL_APPROVE", "REJECT", "AGENT_TOOL", invocation.getToolCode(),
                    "SUCCESS", Map.of("comment", String.valueOf(request.comment())), null);
            return new AgentDtos.InvokeResult(id, STATUS_REJECTED, risk.name(), null,
                    "已驳回", null);
        }
        int approvedCount = invocation.getApprovalCount() == null ? 0 : invocation.getApprovalCount();
        if (risk.needsDualApproval()) {
            if (invocation.getApproverId() != null && invocation.getApproverId().equals(user.getUserId())) {
                throw new BizException(ErrorCode.RECRUIT_TOOL_APPROVER_SELF, "双人复核需由不同审批人完成");
            }
        }
        approvedCount++;
        invocation.setApprovalCount(approvedCount);
        if (invocation.getApproverId() == null) {
            invocation.setApproverId(user.getUserId());
            invocation.setApprovalTime(LocalDateTime.now());
        }
        invocation.setApprovalComment(request.comment());
        int required = risk.needsDualApproval() ? 2 : 1;
        auditService.record("TOOL_APPROVE", "APPROVE", "AGENT_TOOL", invocation.getToolCode(),
                "SUCCESS", Map.of("comment", String.valueOf(request.comment())), null);
        if (approvedCount < required) {
            invocation.setStatus(STATUS_WAIT_APPROVAL);
            invocationMapper.updateById(invocation);
            return new AgentDtos.InvokeResult(id, STATUS_WAIT_APPROVAL, risk.name(), null,
                    "已通过第一位审批，等待复核", formatDeadline(invocation.getApprovalDeadline()));
        }
        invocation.setStatus(STATUS_APPROVED);
        invocationMapper.updateById(invocation);
        return executeApproved(invocation, risk);
    }

    public PageResult<AgentDtos.InvocationVO> page(String status, String toolCode, int pageNum, int pageSize) {
        LambdaQueryWrapper<ToolInvocation> wrapper = new LambdaQueryWrapper<ToolInvocation>()
                .eq(StringUtils.hasText(status), ToolInvocation::getStatus, status)
                .eq(StringUtils.hasText(toolCode), ToolInvocation::getToolCode, toolCode)
                .orderByDesc(ToolInvocation::getId);
        Page<ToolInvocation> page = invocationMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return PageResult.of(page.getRecords().stream().map(this::toVo).toList(),
                page.getTotal(), pageNum, pageSize);
    }

    public AgentDtos.InvocationVO detail(Long id) {
        return toVo(requireInvocation(id));
    }

    /**
     * 审批超时扫描，供定时任务调用。
     */
    public int expireDue() {
        List<ToolInvocation> expired = invocationMapper.selectList(new LambdaQueryWrapper<ToolInvocation>()
                .eq(ToolInvocation::getStatus, STATUS_WAIT_APPROVAL)
                .lt(ToolInvocation::getApprovalDeadline, LocalDateTime.now())
                .last("LIMIT 50"));
        for (ToolInvocation invocation : expired) {
            invocation.setStatus(STATUS_EXPIRED);
            invocationMapper.updateById(invocation);
            auditService.record("TOOL_APPROVE", "EXPIRE", "AGENT_TOOL", invocation.getToolCode(),
                    "SUCCESS", null, "审批超时");
        }
        return expired.size();
    }

    private AgentDtos.InvokeResult executeNow(AgentTool tool, LoginUser user, String masked,
                                              Map<String, Object> params, String idempotencyKey, RiskLevel risk) {
        assertRateLimit(tool, user);
        if ("1".equals(tool.getIdempotent()) && StringUtils.hasText(idempotencyKey)) {
            ToolInvocation done = findIdempotent(user, tool, idempotencyKey, STATUS_SUCCESS);
            if (done != null) {
                return new AgentDtos.InvokeResult(done.getId(), done.getStatus(), done.getRiskLevel(),
                        JsonUtil.toMap(done.getResultSummary()), "幂等命中，返回历史结果", null);
            }
        }
        ToolInvocation invocation = newInvocation(tool, user, masked, params, idempotencyKey, risk);
        invocation.setStatus(STATUS_RUNNING);
        invocationMapper.insert(invocation);
        return doExecute(invocation, risk);
    }

    private AgentDtos.InvokeResult executeApproved(ToolInvocation invocation, RiskLevel risk) {
        assertRateLimit(agentToolService.requirePublished(invocation.getToolCode()),
                SecurityUtils.requireUser());
        invocation.setStatus(STATUS_RUNNING);
        invocationMapper.updateById(invocation);
        return doExecute(invocation, risk);
    }

    private AgentDtos.InvokeResult doExecute(ToolInvocation invocation, RiskLevel risk) {
        Map<String, Object> params = JsonUtil.toMap(invocation.getParamsMasked());
        long start = System.currentTimeMillis();
        recruitMetrics.toolInvoked(risk.name());
        try {
            Object result = dispatch(invocation.getToolCode(), params);
            String json = JsonUtil.safeJson(result);
            boolean truncated = false;
            if (json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_RESULT_BYTES) {
                json = json.substring(0, MAX_RESULT_BYTES / 2) + "...(truncated)";
                truncated = true;
            }
            invocation.setStatus(STATUS_SUCCESS);
            invocation.setResultSummary(json);
            invocation.setResultSize(json.length());
            invocation.setElapsedMs((int) (System.currentTimeMillis() - start));
            invocationMapper.updateById(invocation);
            auditService.record("TOOL_INVOKE", "SUCCESS", "AGENT_TOOL", invocation.getToolCode(),
                    "SUCCESS", null, null);
            return new AgentDtos.InvokeResult(invocation.getId(), STATUS_SUCCESS, risk.name(), result,
                    truncated ? "结果已截断" : "执行成功", null);
        } catch (BizException e) {
            markFailed(invocation, e.getErrorCode().name(), e.getMessage(), start);
            auditService.record("TOOL_INVOKE", "FAILED", "AGENT_TOOL", invocation.getToolCode(),
                    "FAILED", null, e.getMessage());
            return new AgentDtos.InvokeResult(invocation.getId(), STATUS_FAILED, risk.name(), null,
                    e.getMessage(), null);
        } catch (Exception e) {
            log.warn("工具执行失败 {}: {}", invocation.getToolCode(), e.getMessage());
            markFailed(invocation, ErrorCode.INTERNAL.name(), e.getMessage(), start);
            auditService.record("TOOL_INVOKE", "FAILED", "AGENT_TOOL", invocation.getToolCode(),
                    "FAILED", null, e.getMessage());
            return new AgentDtos.InvokeResult(invocation.getId(), STATUS_FAILED, risk.name(), null,
                    "执行失败: " + e.getMessage(), null);
        }
    }

    private Object dispatch(String toolCode, Map<String, Object> p) {
        if (toolCode != null && toolCode.startsWith("mcp.")) {
            return mcpInvokeService.call(toolCode, p);
        }
        return switch (toolCode) {
            case "recruit.mail.search" -> mailMessageService.page(new MailDtos.MailQuery(
                    str(p, "keyword"), str(p, "classifyStatus"), longVal(p, "jobId"), str(p, "fromAddr"),
                    str(p, "dateFrom"), str(p, "dateTo"), 1,
                    Math.min(intVal(p, "pageSize", intVal(p, "limit", 20)), 50),
                    str(p, "tag"), str(p, "hasAttachment"), longVal(p, "accountId")));
            case "recruit.mail.detail" -> mailMessageService.detail(requireLong(p, "mailId"));
            case "recruit.resume.get" -> resumeParseService.detail(resolveResumeId(p));
            case "recruit.candidate.search" -> searchCandidates(p);
            case "recruit.match.list", "recruit.match.report" -> longVal(p, "matchId") != null
                    ? matchService.detail(requireLong(p, "matchId"))
                    : matchService.page(longVal(p, "jobId"), str(p, "decision"),
                            1, Math.min(intVal(p, "pageSize", intVal(p, "limit", 10)), 50));
            case "recruit.match.run" -> matchService.run(new MatchDtos.MatchRunRequest(
                    matchRunResumeIds(p), requireLong(p, "jobId"), boolVal(p, "force")));
            case "recruit.invitation.draft", "recruit.invitation.createDraft" ->
                    invitationService.draft(new InvitationDtos.DraftRequest(
                            requireLong(p, "matchId"), requireStr(p, "interviewTime"), str(p, "interviewMode"),
                            str(p, "location"), str(p, "interviewer"), longVal(p, "templateId")));
            case "recruit.invitation.submit" -> invitationService.submit(requireLong(p, "invitationId"));
            case "recruit.invitation.send" -> invitationService.send(requireLong(p, "invitationId"));
            case "recruit.candidate.updateStatus" -> updateCandidateStatus(p);
            case "recruit.sandbox.exec" -> sandboxExecute(p);
            case "recruit.task.status" -> requireTask(requireLong(p, "taskId"));
            default -> throw new BizException(ErrorCode.RECRUIT_TOOL_NOT_FOUND, "未实现的工具: " + toolCode);
        };
    }

    /**
     * 受控沙箱执行：仅在 recruit.sandbox.mode=docker 时可用，命令以参数列表传递，禁止 shell 拼接。
     */
    private Object sandboxExecute(Map<String, Object> p) {
        if (!sandboxExecutor.available()) {
            throw new BizException(ErrorCode.RECRUIT_TOOL_SANDBOX_DENIED,
                    "沙箱未启用，请配置 recruit.sandbox.mode=docker");
        }
        List<String> command = new ArrayList<>();
        Object raw = p.get("command");
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item != null) {
                    command.add(String.valueOf(item));
                }
            }
        } else if (raw != null && StringUtils.hasText(String.valueOf(raw))) {
            command.add(String.valueOf(raw));
        }
        if (command.isEmpty()) {
            throw new BizException(ErrorCode.RECRUIT_TOOL_SCHEMA_INVALID, "缺少必填参数: command");
        }
        Long timeout = longVal(p, "timeoutMs");
        // 镜像仅使用服务端配置，禁止调用方指定任意镜像
        SandboxResult result = sandboxExecutor.execute(new SandboxRequest(
                null, command, Map.of(), timeout));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("success", result.success());
        payload.put("exitCode", result.exitCode());
        payload.put("stdout", result.stdout());
        payload.put("stderr", result.stderr());
        payload.put("elapsedMs", result.elapsedMs());
        payload.put("truncated", result.truncated());
        return payload;
    }

    private Object searchCandidates(Map<String, Object> p) {        LambdaQueryWrapper<Candidate> wrapper = new LambdaQueryWrapper<Candidate>()
                .eq(Candidate::getDelFlag, "0")
                .like(StringUtils.hasText(str(p, "keyword")), Candidate::getName, str(p, "keyword"))
                .eq(StringUtils.hasText(str(p, "city")), Candidate::getCity, str(p, "city"))
                .eq(StringUtils.hasText(str(p, "status")), Candidate::getStatus, str(p, "status"))
                .orderByDesc(Candidate::getId)
                .last("LIMIT " + Math.min(intVal(p, "pageSize", 20), 50));
        dataScopeService.applyDirect(wrapper, Candidate::getDeptId, Candidate::getOwnerUserId);
        return candidateMapper.selectList(wrapper).stream()
                .map(c -> Map.of(
                        "id", c.getId(),
                        "name", c.getName() == null ? "" : c.getName(),
                        "city", c.getCity() == null ? "" : c.getCity(),
                        "degree", c.getHighestDegree() == null ? "" : c.getHighestDegree(),
                        "years", c.getYearsOfExperience() == null
                                ? java.math.BigDecimal.ZERO : c.getYearsOfExperience(),
                        "jobIntention", c.getJobIntention() == null ? "" : c.getJobIntention(),
                        "status", c.getStatus() == null ? "" : c.getStatus()))
                .toList();
    }

    private Object updateCandidateStatus(Map<String, Object> p) {
        Long candidateId = requireLong(p, "candidateId");
        String status = requireStr(p, "status").toUpperCase();
        Set<String> allowed = Set.of("NEW", "SCREENING", "INTERVIEWING", "REJECTED", "ARCHIVED");
        if (!allowed.contains(status)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "不支持的候选人状态: " + status);
        }
        Candidate candidate = candidateMapper.selectById(candidateId);
        if (candidate == null || !"0".equals(candidate.getDelFlag())) {
            throw new BizException(ErrorCode.NOT_FOUND, "候选人不存在");
        }
        dataScopeService.assertCandidate(candidateId);
        String before = candidate.getStatus();
        candidate.setStatus(status);
        candidateMapper.updateById(candidate);
        auditService.record("CANDIDATE_STATUS", "UPDATE", "CANDIDATE", String.valueOf(candidateId),
                "SUCCESS", Map.of("before", String.valueOf(before), "after", status), null);
        return Map.of("candidateId", candidateId, "before", String.valueOf(before), "after", status);
    }

    private Task requireTask(Long id) {
        Task task = taskMapper.selectById(id);
        if (task == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "任务不存在");
        }
        return task;
    }

    private Long resolveResumeId(Map<String, Object> p) {
        Long resumeId = longVal(p, "resumeId");
        if (resumeId != null) {
            return resumeId;
        }
        String name = str(p, "candidateName");
        if (!StringUtils.hasText(name)) {
            throw new BizException(ErrorCode.RECRUIT_TOOL_SCHEMA_INVALID, "缺少必填参数: resumeId 或 candidateName");
        }
        Candidate candidate = candidateMapper.selectOne(new LambdaQueryWrapper<Candidate>()
                .eq(Candidate::getDelFlag, "0")
                .like(Candidate::getName, name)
                .last("LIMIT 1"));
        if (candidate == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "未找到候选人: " + name);
        }
        dataScopeService.assertCandidate(candidate.getId());
        Resume resume = resumeMapper.selectOne(new LambdaQueryWrapper<Resume>()
                .eq(Resume::getCandidateId, candidate.getId())
                .eq(Resume::getIsCurrent, "1")
                .last("LIMIT 1"));
        if (resume == null) {
            throw new BizException(ErrorCode.RECRUIT_RESUME_NOT_FOUND);
        }
        return resume.getId();
    }

    private List<Long> matchRunResumeIds(Map<String, Object> p) {
        List<Long> ids = longList(p, "resumeIds");
        if (ids.isEmpty()) {
            Long single = longVal(p, "resumeId");
            if (single != null) {
                ids = List.of(single);
            }
        }
        if (ids.isEmpty()) {
            throw new BizException(ErrorCode.RECRUIT_TOOL_SCHEMA_INVALID, "缺少必填参数: resumeIds");
        }
        return ids;
    }

    private ToolInvocation newInvocation(AgentTool tool, LoginUser user, String masked,
                                         Map<String, Object> params, String idempotencyKey, RiskLevel risk) {
        ToolInvocation invocation = new ToolInvocation();
        invocation.setToolCode(tool.getToolCode());
        invocation.setToolVersion(tool.getVersion() == null ? 1 : tool.getVersion());
        invocation.setRiskLevel(risk.name());
        invocation.setInvokerId(user.getUserId());
        invocation.setIdempotencyKey(idempotencyKey);
        invocation.setParamsMasked(masked);
        invocation.setParamsHash(MaskUtil.sha256(JsonUtil.safeJson(params)));
        invocation.setCreateTime(LocalDateTime.now());
        invocation.setTraceId(IdGen.traceId());
        return invocation;
    }

    private ToolInvocation findIdempotent(LoginUser user, AgentTool tool, String key, String status) {
        if (!StringUtils.hasText(key)) {
            return null;
        }
        return invocationMapper.selectOne(new LambdaQueryWrapper<ToolInvocation>()
                .eq(ToolInvocation::getToolCode, tool.getToolCode())
                .eq(ToolInvocation::getInvokerId, user.getUserId())
                .eq(ToolInvocation::getIdempotencyKey, key)
                .eq(ToolInvocation::getStatus, status)
                .orderByDesc(ToolInvocation::getId)
                .last("LIMIT 1"));
    }

    private void assertRateLimit(AgentTool tool, LoginUser user) {
        RiskLevel risk = RiskLevel.of(tool.getRiskLevel());
        int perMinute = tool.getRateLimitPerMin() == null ? risk.getPerMinute() : tool.getRateLimitPerMin();
        int daily = tool.getDailyQuota() == null ? risk.getDailyQuota() : tool.getDailyQuota();
        if (!rateLimiter.allow("tool:" + tool.getToolCode() + ":u:" + user.getUserId(), perMinute, daily)) {
            auditService.record("TOOL_DENIED", "RATE_LIMIT", "AGENT_TOOL", tool.getToolCode(),
                    "DENIED", null, "限流命中");
            throw new BizException(ErrorCode.RECRUIT_TOOL_RATE_LIMITED);
        }
    }

    /**
     * 参数级风险复判：批量/删除语义升级。
     */
    private RiskLevel evaluateRisk(AgentTool tool, Map<String, Object> params) {
        RiskLevel base = RiskLevel.of(tool.getRiskLevel());
        RiskLevel result = base;
        Object items = params.get("items");
        if (items instanceof List<?> list && list.size() > 20) {
            result = RiskLevel.L3;
        }
        int pageSize = intVal(params, "pageSize", 0);
        if (pageSize > 100) {
            result = RiskLevel.L3;
        }
        String json = JsonUtil.safeJson(params).toLowerCase();
        if (json.contains("delete") || json.contains("remove") || json.contains("purge")) {
            result = RiskLevel.L3;
        }
        if (result.ordinal() > base.ordinal()) {
            return result;
        }
        return base;
    }

    private void validateParams(AgentTool tool, Map<String, Object> params) {
        for (String key : params.keySet()) {
            String lower = key.toLowerCase();
            for (String sensitive : SENSITIVE_KEYS) {
                if (lower.contains(sensitive)) {
                    throw new BizException(ErrorCode.BAD_REQUEST, "参数不允许包含敏感字段: " + key);
                }
            }
        }
        if (!StringUtils.hasText(tool.getParamSchema())) {
            return;
        }
        Map<String, Object> schema = JsonUtil.toMap(tool.getParamSchema());
        if (schema.isEmpty()) {
            return;
        }
        Object requiredObj = schema.get("required");
        if (requiredObj instanceof List<?> required) {
            for (Object field : required) {
                if (!params.containsKey(String.valueOf(field))) {
                    throw new BizException(ErrorCode.RECRUIT_TOOL_SCHEMA_INVALID,
                            "缺少必填参数: " + field);
                }
            }
        }
        Object propertiesObj = schema.get("properties");
        if (propertiesObj instanceof Map<?, ?> properties) {
            for (Map.Entry<?, ?> entry : properties.entrySet()) {
                String name = String.valueOf(entry.getKey());
                if (!params.containsKey(name) || !(entry.getValue() instanceof Map<?, ?> rule)) {
                    continue;
                }
                checkField(name, params.get(name), rule);
            }
            if (Boolean.FALSE.equals(schema.get("additionalProperties"))) {
                Set<String> allowed = new HashSet<>();
                properties.keySet().forEach(k -> allowed.add(String.valueOf(k)));
                for (String key : params.keySet()) {
                    if (!allowed.contains(key)) {
                        throw new BizException(ErrorCode.RECRUIT_TOOL_SCHEMA_INVALID, "不支持的参数: " + key);
                    }
                }
            }
        }
    }

    private void checkField(String name, Object value, Map<?, ?> rule) {
        Object type = rule.get("type");
        if (type != null) {
            boolean matched = switch (String.valueOf(type)) {
                case "string" -> value instanceof String;
                case "integer" -> value instanceof Integer || value instanceof Long;
                case "number" -> value instanceof Number;
                case "boolean" -> value instanceof Boolean;
                case "array" -> value instanceof List;
                case "object" -> value instanceof Map;
                default -> true;
            };
            if (!matched) {
                throw new BizException(ErrorCode.RECRUIT_TOOL_SCHEMA_INVALID,
                        "参数类型错误: " + name + " 应为 " + type);
            }
        }
        if (rule.get("enum") instanceof List<?> enums && !enums.isEmpty()
                && enums.stream().noneMatch(e -> String.valueOf(e).equals(String.valueOf(value)))) {
            throw new BizException(ErrorCode.RECRUIT_TOOL_SCHEMA_INVALID, "参数取值不在枚举范围: " + name);
        }
        if (value instanceof Number number) {
            if (rule.get("minimum") instanceof Number min && number.doubleValue() < min.doubleValue()) {
                throw new BizException(ErrorCode.RECRUIT_TOOL_SCHEMA_INVALID, "参数小于最小值: " + name);
            }
            if (rule.get("maximum") instanceof Number max && number.doubleValue() > max.doubleValue()) {
                throw new BizException(ErrorCode.RECRUIT_TOOL_SCHEMA_INVALID, "参数大于最大值: " + name);
            }
        }
        if (value instanceof String text && rule.get("maxLength") instanceof Number maxLength
                && text.length() > maxLength.intValue()) {
            throw new BizException(ErrorCode.RECRUIT_TOOL_SCHEMA_INVALID, "参数超长: " + name);
        }
    }

    private Map<String, Object> mask(Map<String, Object> params) {
        Map<String, Object> result = new LinkedHashMap<>();
        params.forEach((key, value) -> {
            String lower = key.toLowerCase();
            boolean sensitive = lower.contains("phone") || lower.contains("mobile")
                    || lower.contains("email") || lower.contains("idcard");
            result.put(key, sensitive ? "***" : value);
        });
        return result;
    }

    private void markFailed(ToolInvocation invocation, String errorCode, String message, long start) {
        invocation.setStatus(STATUS_FAILED);
        invocation.setErrorCode(errorCode);
        invocation.setErrorMsg(message == null ? null : message.substring(0, Math.min(message.length(), 500)));
        invocation.setElapsedMs((int) (System.currentTimeMillis() - start));
        invocationMapper.updateById(invocation);
    }

    private ToolInvocation requireInvocation(Long id) {
        ToolInvocation invocation = invocationMapper.selectById(id);
        if (invocation == null) {
            throw new BizException(ErrorCode.RECRUIT_TOOL_INVOCATION_NOT_FOUND);
        }
        return invocation;
    }

    private AgentDtos.InvocationVO toVo(ToolInvocation invocation) {
        return new AgentDtos.InvocationVO(invocation.getId(), invocation.getToolCode(), invocation.getRiskLevel(),
                invocation.getInvokerId(), invocation.getStatus(), invocation.getParamsMasked(),
                summarize(invocation.getResultSummary()), invocation.getApproverId(),
                invocation.getApprovalCount(), invocation.getApprovalDeadline(), invocation.getErrorMsg(),
                invocation.getElapsedMs(), invocation.getCreateTime());
    }

    private String summarize(String result) {
        if (result == null) {
            return null;
        }
        return result.length() > 500 ? result.substring(0, 500) + "..." : result;
    }

    private String formatDeadline(LocalDateTime deadline) {
        return deadline == null ? null : deadline.toString();
    }

    private String str(Map<String, Object> params, String key) {
        Object value = params.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private String requireStr(Map<String, Object> params, String key) {
        String value = str(params, key);
        if (!StringUtils.hasText(value)) {
            throw new BizException(ErrorCode.RECRUIT_TOOL_SCHEMA_INVALID, "缺少必填参数: " + key);
        }
        return value;
    }

    private Long requireLong(Map<String, Object> params, String key) {
        Long value = longVal(params, key);
        if (value == null) {
            throw new BizException(ErrorCode.RECRUIT_TOOL_SCHEMA_INVALID, "缺少必填参数: " + key);
        }
        return value;
    }

    private Long longVal(Map<String, Object> params, String key) {
        Object value = params.get(key);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && StringUtils.hasText(text)) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private int intVal(Map<String, Object> params, String key, int defaultValue) {
        Long value = longVal(params, key);
        return value == null ? defaultValue : value.intValue();
    }

    private boolean boolVal(Map<String, Object> params, String key) {
        Object value = params.get(key);
        if (value instanceof Boolean b) {
            return b;
        }
        return value != null && Boolean.parseBoolean(String.valueOf(value));
    }

    private List<Long> longList(Map<String, Object> params, String key) {
        Object value = params.get(key);
        List<Long> result = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Number number) {
                    result.add(number.longValue());
                } else if (item != null) {
                    try {
                        result.add(Long.parseLong(String.valueOf(item)));
                    } catch (NumberFormatException ignored) {
                        // 忽略非法元素
                    }
                }
            }
        }
        return result;
    }
}
