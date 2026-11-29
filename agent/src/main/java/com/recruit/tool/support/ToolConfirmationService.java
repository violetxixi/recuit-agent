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

    private static final String CONFIRM_MESSAGE = "该操作会修改数据，请点击确认卡片后执行";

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
        PendingAction action = registry.createOrGet(
                userId, AgentQueryContext.getSessionId(), toolCode, actionKey, CONFIRM_MESSAGE, replay);
        AgentQueryContext.notifyConfirmRequired(action.id(), toolCode, action.message());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("code", "NEED_CONFIRM");
        body.put("pendingActionId", action.id());
        body.put("tool", toolCode);
        body.put("message", action.message());
        return toJson(body);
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
