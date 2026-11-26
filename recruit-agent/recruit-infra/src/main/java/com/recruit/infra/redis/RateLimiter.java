package com.recruit.infra.redis;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 轻量限流器（本地滑动窗口 + 日配额）。
 * 说明：P0 单实例部署；多实例时替换为 Redis + Lua 令牌桶（SSD 8.6）。
 */
@Component
public class RateLimiter {

    private final Map<String, Deque<Long>> windows = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> dailyCounters = new ConcurrentHashMap<>();
    private final Map<String, LocalDate> dailyDates = new ConcurrentHashMap<>();

    public boolean allow(String key, int perMinute, int dailyQuota) {
        long now = System.currentTimeMillis();
        Deque<Long> window = windows.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (window) {
            while (!window.isEmpty() && now - window.peekFirst() > 60_000L) {
                window.pollFirst();
            }
            if (window.size() >= perMinute) {
                return false;
            }
            window.addLast(now);
        }
        if (dailyQuota > 0) {
            LocalDate today = LocalDate.now();
            LocalDate recorded = dailyDates.get(key);
            if (recorded == null || !recorded.equals(today)) {
                dailyDates.put(key, today);
                dailyCounters.put(key, new AtomicInteger());
            }
            AtomicInteger counter = dailyCounters.computeIfAbsent(key, k -> new AtomicInteger());
            if (counter.incrementAndGet() > dailyQuota) {
                return false;
            }
        }
        return true;
    }
}
