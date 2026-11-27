package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.common.exception.BizException;
import com.recruit.common.security.LoginUser;
import com.recruit.common.security.SecurityUtils;
import com.recruit.common.util.IdGen;
import com.recruit.common.util.JsonUtil;
import com.recruit.domain.dto.AgentDtos;
import com.recruit.domain.dto.ApprovalDtos;
import com.recruit.domain.entity.AgentMessage;
import com.recruit.domain.entity.AgentSession;
import com.recruit.infra.llm.LlmClient;
import com.recruit.infra.mapper.AgentMessageMapper;
import com.recruit.infra.mapper.AgentSessionMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 对话编排：意图识别 → 工具调用（受治理） → 流式输出 → 卡片。
 * P0 使用同步 LLM + 分片推送模拟流式；未配置 Key 时走规则回答。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatService {

    private static final Pattern NUMBER = Pattern.compile("\\b(\\d{1,12})\\b");
    private static final int MAX_CONTEXT_MESSAGES = 10;

    private final AgentSessionMapper sessionMapper;
    private final AgentMessageMapper messageMapper;
    private final ToolInvocationService toolInvocationService;
    private final ApprovalService approvalService;
    private final LlmClient llmClient;

    public void stream(AgentDtos.ChatRequest request, SseEmitter emitter) {
        LoginUser user = SecurityUtils.requireUser();
        AgentSession session = resolveSession(request.sessionNo(), user, request.message());
        AgentMessage userMessage = new AgentMessage();
        userMessage.setSessionId(session.getId());
        userMessage.setSeqNo(nextSeq(session.getId()));
        userMessage.setRole("USER");
        userMessage.setContent(request.message());
        userMessage.setCreateTime(LocalDateTime.now());
        messageMapper.insert(userMessage);

        StringBuilder answer = new StringBuilder();
        AgentDtos.ChatCard card = null;
        try {
            send(emitter, "status", Map.of("stage", "thinking"));
            String toolCode = detectTool(request.message());
            if (toolCode != null) {
                Map<String, Object> params = extractParams(toolCode, request.message());
                if (params != null) {
                    send(emitter, "tool", Map.of("toolCode", toolCode, "status", "RUNNING"));
                    try {
                        AgentDtos.InvokeResult result = toolInvocationService.invoke(
                                new AgentDtos.InvokeRequest(toolCode, params, null));
                        Map<String, Object> event = new HashMap<>();
                        event.put("toolCode", toolCode);
                        event.put("invocationId", result.invocationId());
                        event.put("riskLevel", result.riskLevel());
                        event.put("status", result.status());
                        send(emitter, "tool", event);
                        if ("WAIT_APPROVAL".equals(result.status())) {
                            ApprovalDtos.ApprovalVO approval = approvalService.findByBiz(
                                    "TOOL", result.invocationId());
                            Long approvalId = approval == null ? null : approval.id();
                            send(emitter, "approval_required", Map.of("toolCode", toolCode,
                                    "invocationId", result.invocationId(),
                                    "approvalId", approvalId == null ? "" : approvalId,
                                    "expiresAt", String.valueOf(result.approvalDeadline())));
                            card = approvalCard(toolCode, result, approvalId);
                        } else {
                            card = buildCard(toolCode, result.result());
                        }
                        answer.append(toolNarrative(toolCode, result)).append("\n\n");
                    } catch (BizException e) {
                        send(emitter, "tool", Map.of("toolCode", toolCode, "status", "FAILED"));
                        answer.append("工具调用未完成：").append(e.getMessage()).append("\n\n");
                    }
                }
            }

            String llmAnswer = llmReply(session.getId(), request.message(), answer.toString());
            answer.append(llmAnswer);

            for (String chunk : chunk(answer.toString(), 40)) {
                send(emitter, "delta", Map.of("content", chunk));
            }
            if (card != null) {
                send(emitter, "card", card);
            }

            AgentMessage assistant = new AgentMessage();
            assistant.setSessionId(session.getId());
            assistant.setSeqNo(userMessage.getSeqNo() + 1);
            assistant.setRole("ASSISTANT");
            assistant.setContent(answer.toString());
            if (card != null) {
                assistant.setCardType(card.type());
                assistant.setCardJson(JsonUtil.safeJson(card));
            }
            assistant.setCreateTime(LocalDateTime.now());
            messageMapper.insert(assistant);

            session.setLastActiveTime(LocalDateTime.now());
            sessionMapper.updateById(session);
            send(emitter, "done", Map.of("sessionNo", session.getSessionNo()));
            emitter.complete();
        } catch (Exception e) {
            log.warn("对话处理失败: {}", e.getMessage());
            try {
                send(emitter, "error", Map.of("message", "对话处理失败，请稍后重试"));
            } catch (IOException ignored) {
                // 客户端已断开
            }
            emitter.completeWithError(e);
        }
    }

    public List<AgentDtos.SessionVO> sessions() {
        LoginUser user = SecurityUtils.requireUser();
        return sessionMapper.selectList(new LambdaQueryWrapper<AgentSession>()
                        .eq(AgentSession::getUserId, user.getUserId())
                        .and(w -> w.ne(AgentSession::getStatus, "DELETED")
                                .or().isNull(AgentSession::getStatus))
                        .orderByDesc(AgentSession::getLastActiveTime)
                        .last("LIMIT 20"))
                .stream()
                .map(s -> new AgentDtos.SessionVO(s.getId(), s.getSessionNo(), s.getTitle(), s.getLastActiveTime()))
                .toList();
    }

    public List<AgentDtos.MessageVO> messages(String sessionNo) {
        LoginUser user = SecurityUtils.requireUser();
        AgentSession session = requireOwnedSession(sessionNo, user);
        if (session == null) {
            return List.of();
        }
        return messageMapper.selectList(new LambdaQueryWrapper<AgentMessage>()
                        .eq(AgentMessage::getSessionId, session.getId())
                        .orderByAsc(AgentMessage::getSeqNo))
                .stream()
                .map(m -> new AgentDtos.MessageVO(m.getId(), m.getRole(), m.getContent(),
                        m.getCardType(), m.getCardJson(), m.getCreateTime()))
                .toList();
    }

    /**
     * 会话重命名（FR-CHAT-04）。
     */
    public AgentDtos.SessionVO rename(String sessionNo, String title) {
        LoginUser user = SecurityUtils.requireUser();
        AgentSession session = requireOwnedSession(sessionNo, user);
        if (session == null) {
            throw new BizException(com.recruit.common.exception.ErrorCode.NOT_FOUND, "会话不存在");
        }
        if (!StringUtils.hasText(title)) {
            throw new BizException(com.recruit.common.exception.ErrorCode.BAD_REQUEST, "会话标题不能为空");
        }
        String value = title.trim();
        session.setTitle(value.length() > 60 ? value.substring(0, 60) : value);
        sessionMapper.updateById(session);
        return new AgentDtos.SessionVO(session.getId(), session.getSessionNo(),
                session.getTitle(), session.getLastActiveTime());
    }

    /**
     * 会话删除（FR-CHAT-04）：保留消息用于审计，仅从会话列表移除。
     */
    public void delete(String sessionNo) {
        LoginUser user = SecurityUtils.requireUser();
        AgentSession session = requireOwnedSession(sessionNo, user);
        if (session == null) {
            return;
        }
        session.setStatus("DELETED");
        sessionMapper.updateById(session);
    }

    private AgentSession requireOwnedSession(String sessionNo, LoginUser user) {
        return sessionMapper.selectOne(new LambdaQueryWrapper<AgentSession>()
                .eq(AgentSession::getSessionNo, sessionNo)
                .eq(AgentSession::getUserId, user.getUserId())
                .and(w -> w.ne(AgentSession::getStatus, "DELETED")
                        .or().isNull(AgentSession::getStatus))
                .last("LIMIT 1"));
    }

    private AgentSession resolveSession(String sessionNo, LoginUser user, String message) {
        if (StringUtils.hasText(sessionNo)) {
            AgentSession existing = sessionMapper.selectOne(new LambdaQueryWrapper<AgentSession>()
                    .eq(AgentSession::getSessionNo, sessionNo)
                    .eq(AgentSession::getUserId, user.getUserId())
                    .and(w -> w.ne(AgentSession::getStatus, "DELETED")
                            .or().isNull(AgentSession::getStatus))
                    .last("LIMIT 1"));
            if (existing != null) {
                return existing;
            }
        }
        AgentSession session = new AgentSession();
        session.setSessionNo(StringUtils.hasText(sessionNo) ? sessionNo : IdGen.sessionNo());
        session.setUserId(user.getUserId());
        session.setTitle(message.length() > 30 ? message.substring(0, 30) : message);
        session.setStatus("ACTIVE");
        session.setTokenUsed(0);
        session.setLastActiveTime(LocalDateTime.now());
        session.setCreateTime(LocalDateTime.now());
        sessionMapper.insert(session);
        return session;
    }

    private int nextSeq(Long sessionId) {
        AgentMessage last = messageMapper.selectOne(new LambdaQueryWrapper<AgentMessage>()
                .eq(AgentMessage::getSessionId, sessionId)
                .orderByDesc(AgentMessage::getSeqNo)
                .last("LIMIT 1"));
        return last == null || last.getSeqNo() == null ? 1 : last.getSeqNo() + 1;
    }

    private String detectTool(String message) {
        Long number = firstNumber(message);
        if (message.contains("邮件") || message.toLowerCase().contains("mail")) {
            if (message.contains("详情") && number != null) {
                return "recruit.mail.detail";
            }
            return "recruit.mail.search";
        }
        if (message.contains("简历") && number != null) {
            return "recruit.resume.get";
        }
        if (message.contains("发送邀约") && number != null) {
            return "recruit.invitation.send";
        }
        if (message.contains("匹配") && number != null) {
            return "recruit.match.report";
        }
        return null;
    }

    private Map<String, Object> extractParams(String toolCode, String message) {
        Long number = firstNumber(message);
        Map<String, Object> params = new HashMap<>();
        switch (toolCode) {
            case "recruit.mail.detail" -> params.put("mailId", number);
            case "recruit.mail.search" -> {
                String keyword = message.replaceAll("[？?，,。.\\s]", "")
                        .replace("帮我", "").replace("查一下", "").replace("查询", "").replace("邮件", "");
                params.put("keyword", keyword);
                params.put("pageSize", 10);
            }
            case "recruit.resume.get" -> params.put("resumeId", number);
            case "recruit.match.report" -> params.put("matchId", number);
            case "recruit.invitation.send" -> params.put("invitationId", number);
            default -> {
                return null;
            }
        }
        return params;
    }

    private Long firstNumber(String message) {
        Matcher matcher = NUMBER.matcher(message);
        return matcher.find() ? Long.parseLong(matcher.group(1)) : null;
    }

    private String toolNarrative(String toolCode, AgentDtos.InvokeResult result) {
        if ("WAIT_APPROVAL".equals(result.status())) {
            return "该操作需要审批，已生成审批单 #" + result.invocationId() + "，审批通过后将继续执行。";
        }
        if ("FAILED".equals(result.status())) {
            return "工具执行失败：" + result.message();
        }
        return "已执行 " + toolCode + "，返回 " + result.message() + "。";
    }

    private AgentDtos.ChatCard approvalCard(String toolCode, AgentDtos.InvokeResult result, Long approvalId) {
        List<Map<String, Object>> items = new ArrayList<>();
        Map<String, Object> item = new HashMap<>();
        item.put("工具", toolCode);
        item.put("风险等级", result.riskLevel());
        item.put("状态", "待审批");
        item.put("过期时间", result.approvalDeadline() == null ? "" : result.approvalDeadline());
        items.add(item);
        Map<String, Object> meta = new HashMap<>();
        meta.put("approvalId", approvalId);
        meta.put("invocationId", result.invocationId());
        meta.put("toolCode", toolCode);
        meta.put("riskLevel", result.riskLevel());
        meta.put("status", "PENDING");
        return new AgentDtos.ChatCard("APPROVAL", "需要审批的高风险调用", items, meta);
    }

    private AgentDtos.ChatCard buildCard(String toolCode, Object result) {
        if (!(result instanceof Map<?, ?> map)) {
            return null;
        }
        List<Map<String, Object>> items = new ArrayList<>();
        Object rows = map.get("rows");
        if (rows instanceof List<?> list) {
            for (Object row : list) {
                if (row instanceof Map<?, ?> m) {
                    Map<String, Object> item = new HashMap<>();
                    m.forEach((k, v) -> item.put(String.valueOf(k), v));
                    items.add(item);
                }
            }
        } else {
            Map<String, Object> item = new HashMap<>();
            map.forEach((k, v) -> item.put(String.valueOf(k), v));
            items.add(item);
        }
        if (items.isEmpty()) {
            return null;
        }
        String title = switch (toolCode) {
            case "recruit.mail.search", "recruit.mail.detail" -> "邮件结果";
            case "recruit.resume.get" -> "简历详情";
            case "recruit.match.report", "recruit.match.list" -> "匹配报告";
            case "recruit.invitation.send" -> "邀约发送";
            default -> "工具结果";
        };
        return new AgentDtos.ChatCard("LIST", title, items, null);
    }

    private String llmReply(Long sessionId, String message, String toolContext) {
        Optional<String> llm = llmClient.chat(systemPrompt(),
                buildUserPrompt(sessionId, message, toolContext));
        if (llm.isPresent()) {
            return llm.get();
        }
        return fallbackReply(toolContext);
    }

    private String systemPrompt() {
        return "你是企业招聘邮箱监理助理，只回答招聘相关问题。"
                + "不得自动淘汰候选人，不得自动外发邀约；敏感数据需脱敏。"
                + "回答简洁、分点，必要时提示下一步操作。";
    }

    private String buildUserPrompt(Long sessionId, String message, String toolContext) {
        List<AgentMessage> history = messageMapper.selectList(new LambdaQueryWrapper<AgentMessage>()
                .eq(AgentMessage::getSessionId, sessionId)
                .orderByDesc(AgentMessage::getSeqNo)
                .last("LIMIT " + MAX_CONTEXT_MESSAGES));
        StringBuilder prompt = new StringBuilder("最近对话：\n");
        for (int i = history.size() - 1; i >= 0; i--) {
            AgentMessage item = history.get(i);
            prompt.append(item.getRole()).append(": ").append(item.getContent()).append('\n');
        }
        if (StringUtils.hasText(toolContext)) {
            prompt.append("\n工具结果：").append(toolContext).append('\n');
        }
        prompt.append("\n用户问题：").append(message);
        return prompt.toString();
    }

    private String fallbackReply(String toolContext) {
        if (StringUtils.hasText(toolContext)) {
            return "已获取到系统数据，请查看上方卡片。如需进一步分析，可继续提问。";
        }
        return "当前未接入大模型，我可以帮你完成这些操作："
                + "① 查询招聘邮件 ② 查看简历 ③ 查看匹配报告 ④ 发送已审批邀约。"
                + "请提供具体对象编号，例如「查看匹配报告 1」。";
    }

    private List<String> chunk(String text, int size) {
        List<String> chunks = new ArrayList<>();
        for (int i = 0; i < text.length(); i += size) {
            chunks.add(text.substring(i, Math.min(text.length(), i + size)));
        }
        return chunks;
    }

    private void send(SseEmitter emitter, String event, Object data) throws IOException {
        emitter.send(SseEmitter.event().name(event).data(data));
    }
}
