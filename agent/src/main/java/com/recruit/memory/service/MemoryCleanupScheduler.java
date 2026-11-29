package com.recruit.memory.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 记忆过期清理调度器。
 * <p>
 * 每天凌晨 3:30 清理一次：删除"非永久 + 90 天未访问"的长期偏好记忆。
 * 短期对话记忆不在这里处理——它按"每个会话只保留最近 N 轮"在写入时即时裁剪；
 * 关键信息记忆默认不自动过期（属于用户画像性质的事实数据）。
 * <p>
 * 单次清理失败只记日志，不影响下一次调度与其他业务。
 */
@Component
public class MemoryCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(MemoryCleanupScheduler.class);

    private final AgentMemoryService memoryService;
    /** 短期记忆内存缓存：这里负责"兜底清扫"，日常读写也会顺手淘汰过期会话 */
    private final com.recruit.memory.support.ShortTermMemoryCache shortTermCache;

    public MemoryCleanupScheduler(AgentMemoryService memoryService,
                                  com.recruit.memory.support.ShortTermMemoryCache shortTermCache) {
        this.memoryService = memoryService;
        this.shortTermCache = shortTermCache;
    }

    /** 每天 03:30 执行过期记忆清理 */
    @Scheduled(cron = "0 30 3 * * ?")
    public void cleanup() {
        try {
            memoryService.cleanupExpired();
        } catch (Exception e) {
            log.warn("定时清理 Agent 记忆失败: {}", e.getMessage());
        }
        try {
            int evicted = shortTermCache.evictExpired();
            if (evicted > 0) {
                log.info("清理过期短期记忆缓存会话数={}", evicted);
            }
        } catch (Exception e) {
            log.warn("清理短期记忆缓存失败: {}", e.getMessage());
        }
    }
}
