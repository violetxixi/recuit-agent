package com.recruit.tool.support;

import com.recruit.common.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * 待确认写操作注册表（内存实现，带 TTL 与同会话同工具去重）。
 * <p>
 * 生命周期：
 * <ol>
 *   <li>工具执行器拦截写操作 → {@link #createOrGet} 登记动作并返回 id；</li>
 *   <li>前端展示确认卡片 → 用户确认后调用确认接口 → {@link #consume} 取出并执行；</li>
 *   <li>用户取消或超时 → 直接移除，动作不会执行。</li>
 * </ol>
 * 并发：使用 ConcurrentHashMap；创建/去重方法加锁保证同一会话同一工具只出现一张卡片。
 * 限制：仅本实例内存，后端重启后未确认动作失效；需要跨实例时再升级为 Redis/DB + 参数分发器。
 */
@Component
public class PendingActionRegistry {

    private final Map<String, PendingAction> actions = new ConcurrentHashMap<>();
    private final long ttlMs;

    public PendingActionRegistry(@Value("${agent.confirm.ttl-seconds:300}") long ttlSeconds) {
        this.ttlMs = Math.max(30, ttlSeconds) * 1000L;
    }

    /**
     * 登记待确认动作；同一用户 + 会话 + 工具 + 参数签名已存在未过期动作时直接复用，
     * 避免模型重复发起同一动作刷屏。
     * <p>
     * 参数签名（actionKey）必须区分"同一工具的不同目标"，例如标记第 1 封和第 2 封邮件已读
     * 是两张不同的卡片；否则确认一次只会执行其中一封，造成静默漏执行。
     */
    public synchronized PendingAction createOrGet(Long userId, Long sessionId, String toolCode,
                                                  String actionKey, String title, String target,
                                                  String message, Supplier<String> executor) {
        cleanup();
        for (PendingAction action : actions.values()) {
            if (action.userId().equals(userId)
                    && Objects.equals(action.sessionId(), sessionId)
                    && action.toolCode().equals(toolCode)
                    && Objects.equals(action.actionKey(), actionKey)) {
                return action;
            }
        }
        PendingAction action = new PendingAction(
                UUID.randomUUID().toString().replace("-", ""),
                userId,
                sessionId,
                toolCode,
                actionKey,
                title,
                target,
                message,
                System.currentTimeMillis() + ttlMs,
                copySecurityContext(),
                AgentQueryContext.get(),
                executor);
        actions.put(action.id(), action);
        return action;
    }

    /** 取出待确认动作（确认执行时调用）；不存在/过期/越权都抛业务异常 */
    public PendingAction consume(String id, Long userId) {
        PendingAction action = actions.get(id);
        if (action == null) {
            throw new BusinessException(404, "待确认操作不存在或已执行");
        }
        if (!action.userId().equals(userId)) {
            throw new BusinessException(403, "无权操作他人的待确认动作");
        }
        if (isExpired(action)) {
            actions.remove(id);
            throw new BusinessException("待确认操作已过期，请重新发起");
        }
        actions.remove(id);
        return action;
    }

    /** 取消待确认动作 */
    public void remove(String id, Long userId) {
        PendingAction action = actions.get(id);
        if (action == null) {
            return;
        }
        if (!action.userId().equals(userId)) {
            throw new BusinessException(403, "无权操作他人的待确认动作");
        }
        actions.remove(id);
    }

    /** 查询当前用户在某会话下的待确认动作（页面刷新后恢复卡片） */
    public List<PendingActionView> list(Long userId, Long sessionId) {
        cleanup();
        List<PendingActionView> views = new ArrayList<>();
        for (PendingAction action : actions.values()) {
            if (!action.userId().equals(userId)) {
                continue;
            }
            if (sessionId != null && !sessionId.equals(action.sessionId())) {
                continue;
            }
            views.add(new PendingActionView(action.id(), action.toolCode(),
                    action.title(), action.target(), action.message(), action.expireAt()));
        }
        views.sort(Comparator.comparingLong(PendingActionView::expireAt));
        return views;
    }

    /** 每分钟清理过期动作；没有待确认动作时开销接近零 */
    @Scheduled(fixedDelay = 60_000L)
    public void cleanup() {
        long now = System.currentTimeMillis();
        actions.entrySet().removeIf(entry -> entry.getValue().expireAt() <= now);
    }

    private boolean isExpired(PendingAction action) {
        return action.expireAt() <= System.currentTimeMillis();
    }

    /** 复制登录上下文，避免持有请求线程重建的 SecurityContext 引用 */
    private SecurityContext copySecurityContext() {
        SecurityContext current = SecurityContextHolder.getContext();
        SecurityContext copy = SecurityContextHolder.createEmptyContext();
        copy.setAuthentication(current.getAuthentication());
        return copy;
    }
}
