package com.recruit.memory.dto;

import com.recruit.memory.config.MemoryProperties;
import com.recruit.memory.entity.MemoryConfigEntity;

import java.time.LocalDateTime;

/**
 * 记忆模块当前生效的配置（管理接口返回体，也用于服务内部传递参数）。
 * <p>
 * 来源优先级：memory_config 表 > application.yml 的 memory.*（兜底）。
 */
public class MemorySettingsVO {

    /** 记忆功能总开关 */
    private boolean enabled;
    /** 每个会话保留最近多少轮短期对话 */
    private int shortTermRounds;
    /** 短期记忆内存缓存空闲过期时间（分钟） */
    private int shortTermTtlMinutes;
    /** 非永久长期记忆未访问多少天自动清理 */
    private int longTermExpireDays;
    /** 注入上下文时最多取几条短期对话 */
    private int contextShortTermLimit;
    /** 注入上下文时最多取几条长期偏好 */
    private int contextLongTermLimit;
    /** 注入上下文时最多取几条关键信息 */
    private int contextKeyFactLimit;
    /** 注入上下文字符上限 */
    private int contextMaxChars;
    /** 检索相关度阈值（0~100，0 表示不过滤） */
    private int retrievalThreshold;
    /** 短期记忆内存缓存最多保留多少个会话 */
    private int maxCachedSessions;
    /** 最后修改人（yml 兜底时为 null） */
    private Long updatedBy;
    /** 最后修改时间（yml 兜底时为 null） */
    private LocalDateTime updateTime;

    /** 用 yml 默认值构造：数据库无配置或读取失败时兜底 */
    public static MemorySettingsVO fromProperties(MemoryProperties properties) {
        MemorySettingsVO vo = new MemorySettingsVO();
        vo.setEnabled(properties.isEnabled());
        vo.setShortTermRounds(properties.getShortTermRounds());
        vo.setShortTermTtlMinutes(properties.getShortTermTtlMinutes());
        vo.setLongTermExpireDays(properties.getLongTermExpireDays());
        vo.setContextShortTermLimit(properties.getContextShortTermLimit());
        vo.setContextLongTermLimit(properties.getContextLongTermLimit());
        vo.setContextKeyFactLimit(properties.getContextKeyFactLimit());
        vo.setContextMaxChars(properties.getContextMaxChars());
        vo.setRetrievalThreshold(properties.getRetrievalThreshold());
        vo.setMaxCachedSessions(properties.getMaxCachedSessions());
        return vo;
    }

    /** 用数据库记录构造；字段为 null 时沿用 yml 默认值，避免历史数据缺列导致 NPE */
    public static MemorySettingsVO fromEntity(MemoryConfigEntity entity, MemoryProperties properties) {
        MemorySettingsVO vo = fromProperties(properties);
        if (entity == null) {
            return vo;
        }
        if (entity.getEnabled() != null) {
            vo.setEnabled(entity.getEnabled() == 1);
        }
        vo.setShortTermRounds(positive(entity.getShortTermRounds(), vo.getShortTermRounds()));
        vo.setShortTermTtlMinutes(positive(entity.getShortTermTtlMinutes(), vo.getShortTermTtlMinutes()));
        vo.setLongTermExpireDays(positive(entity.getLongTermExpireDays(), vo.getLongTermExpireDays()));
        vo.setContextShortTermLimit(positive(entity.getContextShortTermLimit(), vo.getContextShortTermLimit()));
        vo.setContextLongTermLimit(positive(entity.getContextLongTermLimit(), vo.getContextLongTermLimit()));
        vo.setContextKeyFactLimit(positive(entity.getContextKeyFactLimit(), vo.getContextKeyFactLimit()));
        vo.setContextMaxChars(positive(entity.getContextMaxChars(), vo.getContextMaxChars()));
        vo.setMaxCachedSessions(positive(entity.getMaxCachedSessions(), vo.getMaxCachedSessions()));
        if (entity.getRetrievalThreshold() != null) {
            vo.setRetrievalThreshold(Math.max(0, Math.min(100, entity.getRetrievalThreshold())));
        }
        vo.setUpdatedBy(entity.getUpdatedBy());
        vo.setUpdateTime(entity.getUpdateTime());
        return vo;
    }

    private static int positive(Integer value, int fallback) {
        return value == null || value <= 0 ? fallback : value;
    }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public int getShortTermRounds() { return shortTermRounds; }
    public void setShortTermRounds(int shortTermRounds) { this.shortTermRounds = shortTermRounds; }

    public int getShortTermTtlMinutes() { return shortTermTtlMinutes; }
    public void setShortTermTtlMinutes(int shortTermTtlMinutes) { this.shortTermTtlMinutes = shortTermTtlMinutes; }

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

    public int getRetrievalThreshold() { return retrievalThreshold; }
    public void setRetrievalThreshold(int retrievalThreshold) { this.retrievalThreshold = retrievalThreshold; }

    public int getMaxCachedSessions() { return maxCachedSessions; }
    public void setMaxCachedSessions(int maxCachedSessions) { this.maxCachedSessions = maxCachedSessions; }

    public Long getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(Long updatedBy) { this.updatedBy = updatedBy; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
