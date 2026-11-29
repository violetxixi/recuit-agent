package com.recruit.memory.support;

import com.recruit.memory.dto.MemorySettingsVO;
import com.recruit.memory.service.MemorySettingsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * 短期记忆内存缓存（双轨记忆的"快"轨道）。
 * <p>
 * 存什么：每个会话最近 N 轮「用户输入 + 助手回复」，用于下一轮对话的即时上下文，
 * 避免每次生成前都去数据库翻短期记忆。
 * <p>
 * 与数据库的关系：数据库仍是唯一持久化来源（agent_memory），本缓存只是加速层：
 * <ul>
 *   <li>读：优先读缓存；缓存没有（进程重启 / 多实例 / 会话被淘汰）则回落到数据库；</li>
 *   <li>写：与数据库写入同时进行，缓存写失败不影响主流程（内存操作，实际不会失败）；</li>
 *   <li>过期：会话空闲超过 {@code shortTermTtlMinutes} 自动淘汰；定时任务也会定期清扫。</li>
 * </ul>
 * 防内存泄漏的三道闸门：
 * <ol>
 *   <li>单会话只保留最近 N 轮（N 可配置）；</li>
 *   <li>全局最多保留 M 个会话（LRU 淘汰最久未访问的会话）；</li>
 *   <li>空闲超过 TTL 的会话在每次读写和定时清理时移除。</li>
 * </ol>
 * 线程安全：所有公开方法都是 synchronized，内部用 LinkedHashMap(accessOrder=true) 维护 LRU 顺序。
 */
@Component
public class ShortTermMemoryCache {

    /** 单轮短期记忆（用户输入 + 助手回复），timestamp 用于 TTL 与展示排序 */
    public record Round(String userInput, String reply, long timestamp) {
    }

    private final MemorySettingsService settings;
    /** 时钟：生产用系统时间，单元测试注入可控时间以验证过期逻辑 */
    private final LongSupplier clock;

    /** key = userId:sessionId，value = 该会话的轮次队列；accessOrder 保证最近访问的会话在末尾 */
    private final Map<String, Session> sessions = new LinkedHashMap<>(64, 0.75f, true);

    // 存在两个构造器（另一个供单元测试注入时钟），必须显式指定 Spring 使用哪一个，
    // 否则 Spring 6 会按"需要无参构造器"处理并启动失败。
    @Autowired
    public ShortTermMemoryCache(MemorySettingsService settings) {
        this(settings, System::currentTimeMillis);
    }

    /** 包级可见：仅用于单元测试注入时钟 */
    ShortTermMemoryCache(MemorySettingsService settings, LongSupplier clock) {
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * 追加一轮对话。
     * <p>
     * sessionId 为空（会话未落库，如数据库不可用）时不缓存：没有稳定的会话 key，缓存了也无法命中。
     */
    public synchronized void append(Long userId, Long sessionId, String userInput, String reply) {
        if (userId == null || sessionId == null) {
            return;
        }
        if ((userInput == null || userInput.isBlank()) && (reply == null || reply.isBlank())) {
            return;
        }
        MemorySettingsVO config = settings.current();
        long now = clock.getAsLong();
        String key = key(userId, sessionId);
        Session session = sessions.get(key);
        if (session == null) {
            session = new Session();
            sessions.put(key, session);
        }
        session.rounds.addLast(new Round(nullToEmpty(userInput), nullToEmpty(reply), now));
        session.lastAccess = now;
        // 闸门 1：单会话只保留最近 N 轮
        int roundsLimit = Math.max(1, config.getShortTermRounds());
        while (session.rounds.size() > roundsLimit) {
            session.rounds.removeFirst();
        }
        // 闸门 2：写入时顺带清掉过期会话（避免只有读操作才触发清理）
        evictExpired(now, ttlMillis(config));
        // 闸门 3：会话数超限时按 LRU 淘汰最久未访问的（迭代顺序即访问顺序，第一个就是最旧）
        evictOverflow(config.getMaxCachedSessions());
    }

    /**
     * 读取会话最近若干轮（按时间正序）。
     * <p>
     * 会话已过期时返回空列表并顺手移除；返回的是快照副本，调用方修改不影响缓存。
     */
    public synchronized List<Round> recent(Long userId, Long sessionId) {
        if (userId == null || sessionId == null) {
            return List.of();
        }
        String key = key(userId, sessionId);
        Session session = sessions.get(key);
        if (session == null) {
            return List.of();
        }
        MemorySettingsVO config = settings.current();
        long now = clock.getAsLong();
        if (now - session.lastAccess > ttlMillis(config)) {
            sessions.remove(key);
            return List.of();
        }
        session.lastAccess = now;
        int limit = Math.max(1, config.getContextShortTermLimit());
        List<Round> all = new ArrayList<>(session.rounds);
        if (all.size() <= limit) {
            return List.copyOf(all);
        }
        return List.copyOf(all.subList(all.size() - limit, all.size()));
    }

    /** 结束/清空某个会话的短期记忆（用户清空记忆或会话删除时调用） */
    public synchronized void clearSession(Long userId, Long sessionId) {
        if (userId == null || sessionId == null) {
            return;
        }
        sessions.remove(key(userId, sessionId));
    }

    /** 清空全部缓存（用户清空自己全部记忆时可整体失效，代价是下一次多一次数据库查询） */
    public synchronized void clearAll() {
        sessions.clear();
    }

    /** 清理所有过期会话，返回清理数量（由定时任务调用） */
    public synchronized int evictExpired() {
        return evictExpired(clock.getAsLong(), ttlMillis(settings.current()));
    }

    /** 当前缓存的会话数（监控/测试用） */
    public synchronized int sessionCount() {
        return sessions.size();
    }

    // ---------------- 内部实现 ----------------

    private int evictExpired(long now, long ttl) {
        int removed = 0;
        Iterator<Map.Entry<String, Session>> iterator = sessions.entrySet().iterator();
        while (iterator.hasNext()) {
            Session session = iterator.next().getValue();
            if (now - session.lastAccess > ttl) {
                iterator.remove();
                removed++;
            }
        }
        return removed;
    }

    private void evictOverflow(int maxSessions) {
        int limit = Math.max(1, maxSessions);
        Iterator<Map.Entry<String, Session>> iterator = sessions.entrySet().iterator();
        while (sessions.size() > limit && iterator.hasNext()) {
            iterator.next();
            iterator.remove();
        }
    }

    private long ttlMillis(MemorySettingsVO config) {
        return Math.max(1, config.getShortTermTtlMinutes()) * 60_000L;
    }

    private String key(Long userId, Long sessionId) {
        return userId + ":" + sessionId;
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /** 单个会话的轮次队列（只在锁内访问，不需要额外同步） */
    private static final class Session {
        private final Deque<Round> rounds = new ArrayDeque<>();
        private long lastAccess;
    }
}
