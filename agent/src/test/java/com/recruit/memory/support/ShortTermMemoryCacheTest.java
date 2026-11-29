package com.recruit.memory.support;

import com.recruit.memory.config.MemoryProperties;
import com.recruit.memory.mapper.MemoryConfigMapper;
import com.recruit.memory.service.MemorySettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 短期记忆内存缓存单元测试。
 * <p>
 * 覆盖三道防泄漏闸门（单会话轮数上限 / TTL 过期 / 总会话数 LRU 淘汰）以及清空语义。
 * 时钟用可控的 {@link AtomicLong} 注入，不依赖 Thread.sleep，测试稳定且快。
 */
class ShortTermMemoryCacheTest {

    private static final Long ME = 1L;

    private MemoryProperties properties;
    private ShortTermMemoryCache cache;
    private AtomicLong now;

    @BeforeEach
    void setUp() {
        properties = new MemoryProperties();
        MemoryConfigMapper configMapper = mock(MemoryConfigMapper.class);
        // 配置表无记录 → 走 yml 默认值
        when(configMapper.selectById(1L)).thenReturn(null);
        MemorySettingsService settings = new MemorySettingsService(configMapper, properties);
        now = new AtomicLong(1_000_000L);
        cache = new ShortTermMemoryCache(settings, now::get);
    }

    @Test
    @DisplayName("单会话只保留最近 N 轮，超出淘汰最旧的")
    void appendKeepsOnlyRecentRounds() {
        properties.setShortTermRounds(3);
        properties.setContextShortTermLimit(10);

        for (int i = 1; i <= 5; i++) {
            now.addAndGet(1_000L);
            cache.append(ME, 10L, "问题" + i, "回答" + i);
        }

        List<ShortTermMemoryCache.Round> rounds = cache.recent(ME, 10L);
        assertThat(rounds).hasSize(3);
        assertThat(rounds).extracting(ShortTermMemoryCache.Round::userInput)
                .containsExactly("问题3", "问题4", "问题5");
    }

    @Test
    @DisplayName("会话空闲超过 TTL 后自动过期，读取返回空并移除会话")
    void idleSessionExpiresByTtl() {
        properties.setShortTermTtlMinutes(1);
        cache.append(ME, 10L, "你好", "您好");
        assertThat(cache.recent(ME, 10L)).hasSize(1);

        // 推进 2 分钟：超过 1 分钟 TTL
        now.addAndGet(2 * 60_000L);

        assertThat(cache.recent(ME, 10L)).isEmpty();
        assertThat(cache.sessionCount()).isZero();
    }

    @Test
    @DisplayName("会话数超过上限时按 LRU 淘汰最久未访问的会话，防止内存无限增长")
    void sessionsOverLimitEvictedByLru() {
        properties.setMaxCachedSessions(2);
        properties.setShortTermTtlMinutes(600);
        for (long session = 1; session <= 10; session++) {
            cache.append(ME, session, "问题", "回答");
        }

        assertThat(cache.sessionCount()).isEqualTo(2);
        // 最早的两个会话被淘汰
        assertThat(cache.recent(ME, 1L)).isEmpty();
        assertThat(cache.recent(ME, 2L)).isEmpty();
        assertThat(cache.recent(ME, 10L)).hasSize(1);
    }

    @Test
    @DisplayName("sessionId 为空（对话未落库）时不缓存")
    void nullSessionNotCached() {
        cache.append(ME, null, "问题", "回答");

        assertThat(cache.sessionCount()).isZero();
        assertThat(cache.recent(ME, null)).isEmpty();
    }

    @Test
    @DisplayName("清空单个会话 / 全部会话")
    void clearSessionAndAll() {
        cache.append(ME, 1L, "a", "b");
        cache.append(ME, 2L, "c", "d");

        cache.clearSession(ME, 1L);
        assertThat(cache.recent(ME, 1L)).isEmpty();
        assertThat(cache.recent(ME, 2L)).hasSize(1);

        cache.clearAll();
        assertThat(cache.sessionCount()).isZero();
    }

    @Test
    @DisplayName("定时清扫只移除过期会话，保留活跃会话")
    void evictExpiredOnlyRemovesIdleSessions() {
        // TTL 设为 2 分钟：写入会话 2 时（会话 1 空闲 90s < 120s）不会触发 append 内部的顺带清理，
        // 再推进 40s 后由 evictExpired() 单独清理会话 1，才能验证"只清理过期、保留活跃"。
        properties.setShortTermTtlMinutes(2);
        cache.append(ME, 1L, "旧", "旧");
        now.addAndGet(90_000L);          // 会话 1 空闲 90 秒（尚未过期）
        cache.append(ME, 2L, "新", "新"); // 会话 2 刚写入
        now.addAndGet(40_000L);          // 会话 1 空闲 130s > 120s；会话 2 仅空闲 40s

        int evicted = cache.evictExpired();

        assertThat(evicted).isEqualTo(1);
        assertThat(cache.recent(ME, 1L)).isEmpty();
        assertThat(cache.recent(ME, 2L)).hasSize(1);
    }
}
