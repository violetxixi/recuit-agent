package com.recruit.tool.support;

import com.recruit.auth.CurrentUserHolder;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Agent 本轮请求上下文：用户输入、会话 id、工具事件监听。
 * <p>
 * 为什么需要两层存储：
 * <ul>
 *   <li><b>ThreadLocal</b>：同步链路中工具调用与请求同线程，读写最快；</li>
 *   <li><b>按 userId 的并发 Map</b>：流式链路中工具可能由 HTTP 回调线程执行，
 *       ThreadLocal 不会自动传递；用 userId 作为兜底键，保证日志与 SSE 事件仍能拿到
 *       当前会话/输入。同一用户同时发起多条流式对话时以最后一次设置为准，属于可接受降级。</li>
 * </ul>
 * 约束：一次对话结束必须调用 {@link #clear(Long)}，避免线程复用或用户级缓存串数据。
 */
public final class AgentQueryContext {

    /** 落库长度上限：与 tool_call_log.query_text 列宽匹配 */
    private static final int MAX_LENGTH = 500;

    private static final ThreadLocal<String> QUERY = new ThreadLocal<>();
    private static final ThreadLocal<Long> SESSION_ID = new ThreadLocal<>();
    private static final ThreadLocal<ToolCallListener> LISTENER = new ThreadLocal<>();

    /** 按用户兜底：流式回调线程拿不到 ThreadLocal 时使用 */
    private static final Map<Long, ContextState> ACTIVE = new ConcurrentHashMap<>();

    private record ContextState(String query, Long sessionId, ToolCallListener listener) {
    }

    private AgentQueryContext() {
    }

    /** 设置完整上下文（推荐在每次对话开始时调用） */
    public static void set(Long userId, Long sessionId, String query, ToolCallListener listener) {
        String flat = flatten(query);
        if (flat == null) {
            QUERY.remove();
        } else {
            QUERY.set(flat);
        }
        if (sessionId == null) {
            SESSION_ID.remove();
        } else {
            SESSION_ID.set(sessionId);
        }
        if (listener == null) {
            LISTENER.remove();
        } else {
            LISTENER.set(listener);
        }
        if (userId != null) {
            ACTIVE.put(userId, new ContextState(flat, sessionId, listener));
        }
    }

    /** 兼容旧调用：只设置用户输入（不改变会话/监听） */
    public static void set(String query) {
        String flat = flatten(query);
        if (flat == null) {
            QUERY.remove();
        } else {
            QUERY.set(flat);
        }
        Long userId = currentUserIdQuietly();
        if (userId != null) {
            ACTIVE.computeIfPresent(userId,
                    (key, old) -> new ContextState(flat, old.sessionId(), old.listener()));
        }
    }

    /** 本轮用户输入；没有则返回 null */
    public static String get() {
        String local = QUERY.get();
        if (local != null) {
            return local;
        }
        ContextState state = activeState();
        return state == null ? null : state.query();
    }

    /** 本轮会话 id；没有则返回 null */
    public static Long getSessionId() {
        Long local = SESSION_ID.get();
        if (local != null) {
            return local;
        }
        ContextState state = activeState();
        return state == null ? null : state.sessionId();
    }

    /** 本轮工具事件监听；没有则返回 null */
    public static ToolCallListener getListener() {
        ToolCallListener local = LISTENER.get();
        if (local != null) {
            return local;
        }
        ContextState state = activeState();
        return state == null ? null : state.listener();
    }

    /** 工具开始事件（异常静默，绝不影响工具执行） */
    public static void notifyToolStart(String toolCode) {
        ToolCallListener listener = getListener();
        if (listener == null) {
            return;
        }
        try {
            listener.onToolStart(toolCode);
        } catch (RuntimeException ignore) {
            // 前端连接断开等异常由监听器自行处理，这里只保证不冒泡
        }
    }

    /** 工具结束事件 */
    public static void notifyToolEnd(String toolCode, boolean success, long elapsedMs) {
        ToolCallListener listener = getListener();
        if (listener == null) {
            return;
        }
        try {
            listener.onToolEnd(toolCode, success, elapsedMs);
        } catch (RuntimeException ignore) {
            // 同上
        }
    }

    /** 写操作需要确认事件 */
    public static void notifyConfirmRequired(String pendingActionId, String toolCode, String title,
                                             String target, String message) {
        ToolCallListener listener = getListener();
        if (listener == null) {
            return;
        }
        try {
            listener.onConfirmRequired(pendingActionId, toolCode, title, target, message);
        } catch (RuntimeException ignore) {
            // 同上
        }
    }

    /** 清理当前线程与指定用户的兜底上下文，必须在对话结束时调用 */
    public static void clear(Long userId) {
        QUERY.remove();
        SESSION_ID.remove();
        LISTENER.remove();
        if (userId != null) {
            ACTIVE.remove(userId);
        }
    }

    /** 兼容旧调用：清理线程上下文，并尝试清理当前用户的兜底上下文 */
    public static void clear() {
        QUERY.remove();
        SESSION_ID.remove();
        LISTENER.remove();
        Long userId = currentUserIdQuietly();
        if (userId != null) {
            ACTIVE.remove(userId);
        }
    }

    private static ContextState activeState() {
        Long userId = currentUserIdQuietly();
        return userId == null ? null : ACTIVE.get(userId);
    }

    private static Long currentUserIdQuietly() {
        try {
            return CurrentUserHolder.getUserId();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String flatten(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        String flat = query.replaceAll("\\s+", " ").trim();
        return flat.length() <= MAX_LENGTH ? flat : flat.substring(0, MAX_LENGTH);
    }
}
