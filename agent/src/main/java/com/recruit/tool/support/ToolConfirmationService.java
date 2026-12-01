package com.recruit.tool.support;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 写操作确认门禁（P2）。
 * <p>
 * 工作方式：
 * <ol>
 *   <li>工具执行器在真正执行前调用 {@link #gate}；目录中 needConfirm=true 的写工具不会立即执行；</li>
 *   <li>登记待确认动作，返回 {@code code=NEED_CONFIRM} 的结构化结果，模型据此提示用户去点确认卡片；</li>
 *   <li>用户确认后由确认接口调用 {@link #approve}，在保存的登录上下文里重放动作；</li>
 *   <li>用户取消/超时则由注册表移除，动作永不执行。</li>
 * </ol>
 * 读工具、needConfirm=false 的工具、以及已确认重放都直接放行。
 */
@Service
public class ToolConfirmationService {

    private static final Logger log = LoggerFactory.getLogger(ToolConfirmationService.class);

    private static final String CONFIRM_MESSAGE = "该操作会修改数据，请点击「确认执行」后生效";

    /** 写工具编码 → 用户可读标题；未收录的工具回退显示工具编码 */
    private static final Map<String, String> TOOL_TITLES = Map.ofEntries(
            Map.entry("markMailRead", "标记邮件已读"),
            Map.entry("markMailUnread", "标记邮件未读"),
            Map.entry("classifyMail", "邮件简历分类"),
            Map.entry("reviewMailClassification", "人工审核邮件分类"),
            Map.entry("reparseResume", "重新解析简历"),
            Map.entry("updateResumeFields", "修正简历字段"),
            Map.entry("importResumeFromMail", "从邮件导入简历"),
            Map.entry("runResumeMatch", "发起简历-岗位匹配"),
            Map.entry("sendInterviewInvitation", "发送面试邀约")
    );

    private final PendingActionRegistry registry;
    private final ObjectMapper objectMapper;

    public ToolConfirmationService(PendingActionRegistry registry, ObjectMapper objectMapper) {
        this.registry = registry;
        this.objectMapper = objectMapper;
    }

    /**
     * 判断是否需要确认。
     *
     * @param toolCode  工具编码
     * @param actionKey 动作参数签名（如 "markMailRead:12"），用于区分同一工具的不同目标；
     *                  只读工具或无参数工具可传 null
     * @param replay    用户确认后重新执行的动作，返回统一 JSON
     * @return null 表示放行；非 null 是可直接回传给模型的 NEED_CONFIRM JSON
     */
    public String gate(String toolCode, String actionKey, Supplier<String> replay) {
        AgentToolCatalog.ToolMeta meta = AgentToolCatalog.of(toolCode);
        if (meta == null || !meta.needConfirm() || ToolConfirmationContext.isApproved(toolCode)) {
            return null;
        }
        Long userId = currentUserIdQuietly();
        if (userId == null) {
            return toJson(errorBody("请先登录后再执行该操作"));
        }
        String title = titleOf(toolCode);
        String target = targetOf(toolCode, actionKey);
        PendingAction action = registry.createOrGet(
                userId, AgentQueryContext.getSessionId(), toolCode, actionKey, title, target,
                CONFIRM_MESSAGE, replay);
        AgentQueryContext.notifyConfirmRequired(action.id(), toolCode, title, target, action.message());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("code", "NEED_CONFIRM");
        body.put("pendingActionId", action.id());
        body.put("tool", toolCode);
        body.put("title", title);
        body.put("target", target);
        body.put("message", action.message());
        return toJson(body);
    }

    /** 工具编码 → 用户可读标题 */
    private String titleOf(String toolCode) {
        return TOOL_TITLES.getOrDefault(toolCode, toolCode);
    }

    /**
     * 动作参数签名 → 用户可读目标。
     * <p>
     * 只做展示用途：解析失败时原样返回签名，保证卡片至少有可追溯信息。
     */
    private String targetOf(String toolCode, String actionKey) {
        if (actionKey == null || actionKey.isBlank()) {
            return "";
        }
        String[] parts = actionKey.split(":");
        try {
            return switch (toolCode) {
                case "markMailRead", "markMailUnread" -> "邮件序号：" + parts[1];
                case "classifyMail", "importResumeFromMail" -> "邮件 ID：" + parts[1];
                case "reviewMailClassification" -> "分类记录 ID：" + parts[1]
                        + "（结论：" + ("true".equalsIgnoreCase(parts[2]) ? "是简历" : "不是简历") + "）";
                case "reparseResume", "updateResumeFields" -> "简历 ID：" + parts[1];
                case "runResumeMatch" -> "岗位 ID：" + parts[1];
                case "sendInterviewInvitation" -> "简历 ID：" + parts[1] + "，岗位 ID：" + parts[2];
                default -> actionKey;
            };
        } catch (RuntimeException e) {
            return actionKey;
        }
    }

    /** 用户确认：在发起时的登录上下文中重放动作，返回动作结果 */
    public Map<String, Object> approve(String id) {
        Long userId = requireUserId();
        PendingAction action = registry.consume(id, userId);
        SecurityContext previous = SecurityContextHolder.getContext();
        try {
            SecurityContextHolder.setContext(action.securityContext());
            AgentQueryContext.set(userId, action.sessionId(), action.queryText(), null);
            String json = ToolConfirmationContext.runApproved(action.toolCode(), action.executor());
            if (json == null || json.isBlank()) {
                return errorBody("操作执行失败，请稍后重试");
            }
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() { });
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warn("确认执行失败 tool={}, id={}: {}", action.toolCode(), id, e.getMessage());
            return errorBody("操作执行失败，请稍后重试");
        } finally {
            SecurityContextHolder.setContext(previous);
            AgentQueryContext.clear(userId);
        }
    }

    /** 用户取消 */
    public void reject(String id) {
        registry.remove(id, requireUserId());
    }

    /** 查询当前用户待确认动作（页面刷新后恢复卡片） */
    public List<PendingActionView> list(Long sessionId) {
        return registry.list(requireUserId(), sessionId);
    }

    private Long requireUserId() {
        Long userId = currentUserIdQuietly();
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        return userId;
    }

    private Long currentUserIdQuietly() {
        try {
            return CurrentUserHolder.getUserId();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private Map<String, Object> errorBody(String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("message", message);
        return body;
    }

    private String toJson(Map<String, Object> body) {
        try {
            return objectMapper.writeValueAsString(body);
        } catch (Exception e) {
            return "{\"success\":false,\"message\":\"结果序列化失败\"}";
        }
    }
}
