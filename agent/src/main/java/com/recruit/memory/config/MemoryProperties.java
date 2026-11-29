package com.recruit.memory.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Agent 记忆模块配置，对应 application.yml 中 memory.* 前缀。
 * <p>
 * 关键策略参数：
 * <ul>
 *   <li>{@link #shortTermRounds}：短期对话记忆每个会话保留的轮数（默认 20）；</li>
 *   <li>{@link #longTermExpireDays}：非永久长期记忆"未访问"多久自动清理（默认 90 天）；</li>
 *   <li>三个 context-limit：生成回复前最多注入多少条，避免挤压用户输入；</li>
 *   <li>捕获线程池：异步写记忆，不阻塞对话返回。</li>
 * </ul>
 */
@ConfigurationProperties(prefix = "memory")
public class MemoryProperties {

    /** 记忆功能总开关；关闭后不检索、不捕获，管理接口仍可查看历史记忆 */
    private boolean enabled = true;

    /** 短期对话记忆每个会话保留的轮数（超出后删除最旧的） */
    private int shortTermRounds = 20;

    /** 短期记忆内存缓存空闲过期时间（分钟）：超过该时间没有新交互的会话从内存淘汰 */
    private int shortTermTtlMinutes = 180;

    /** 检索相关度阈值（0~100）：0 表示不做阈值过滤，保持"关键词命中 + 重要度"的原始排序结果 */
    private int retrievalThreshold = 0;

    /** 短期记忆内存缓存最多保留多少个会话（LRU 淘汰，防止内存无限增长） */
    private int maxCachedSessions = 500;

    /** 非永久长期记忆"未访问"自动清理天数（从 last_access_time 起算） */
    private int longTermExpireDays = 90;

    /** 生成回复前最多注入的短期对话记忆条数 */
    private int contextShortTermLimit = 6;

    /** 生成回复前最多注入的长期偏好条数 */
    private int contextLongTermLimit = 8;

    /** 生成回复前最多注入的关键信息条数 */
    private int contextKeyFactLimit = 8;

    /** 注入上下文的字符上限：超出后截断，防止记忆挤占用户本次输入 */
    private int contextMaxChars = 2000;

    /** 异步捕获记忆的线程数（写库失败/队列满都不影响对话） */
    private int captureThreadPoolSize = 2;

    /** 异步捕获队列容量：满了直接丢弃，绝不阻塞对话线程 */
    private int captureQueueCapacity = 500;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public int getShortTermRounds() { return shortTermRounds; }
    public void setShortTermRounds(int shortTermRounds) { this.shortTermRounds = shortTermRounds; }

    public int getShortTermTtlMinutes() { return shortTermTtlMinutes; }
    public void setShortTermTtlMinutes(int shortTermTtlMinutes) { this.shortTermTtlMinutes = shortTermTtlMinutes; }

    public int getRetrievalThreshold() { return retrievalThreshold; }
    public void setRetrievalThreshold(int retrievalThreshold) { this.retrievalThreshold = retrievalThreshold; }

    public int getMaxCachedSessions() { return maxCachedSessions; }
    public void setMaxCachedSessions(int maxCachedSessions) { this.maxCachedSessions = maxCachedSessions; }

    public int getLongTermExpireDays() { return longTermExpireDays; }
    public void setLongTermExpireDays(int longTermExpireDays) { this.longTermExpireDays = longTermExpireDays; }

    public int getContextShortTermLimit() { return contextShortTermLimit; }
    public void setContextShortTermLimit(int contextShortTermLimit) { this.contextShortTermLimit = contextShortTermLimit; }

    public int getContextLongTermLimit() { return contextLongTermLimit; }
    public void setContextLongTermLimit(int contextLongTermLimit) { this.contextLongTermLimit = contextLongTermLimit; }

    public int getContextKeyFactLimit() { return contextKeyFactLimit; }
    public void setContextKeyFactLimit(int contextKeyFactLimit) { this.contextKeyFactLimit = contextKeyFactLimit; }

    public int getContextMaxChars() { return contextMaxChars; }
    public void setContextMaxChars(int contextMaxChars) { this.contextMaxChars = contextMaxChars; }

    public int getCaptureThreadPoolSize() { return captureThreadPoolSize; }
    public void setCaptureThreadPoolSize(int captureThreadPoolSize) { this.captureThreadPoolSize = captureThreadPoolSize; }

    public int getCaptureQueueCapacity() { return captureQueueCapacity; }
    public void setCaptureQueueCapacity(int captureQueueCapacity) { this.captureQueueCapacity = captureQueueCapacity; }
}
