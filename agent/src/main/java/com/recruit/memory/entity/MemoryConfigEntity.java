package com.recruit.memory.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * Agent 记忆全局配置（表 memory_config，固定只有 id=1 一行）。
 * <p>
 * 这里只存"可调参数"，业务默认值仍在 {@link com.recruit.memory.config.MemoryProperties}：
 * 表里没有记录（或读取失败）时回退到 yml，保证任何情况下记忆模块都能运行。
 */
@TableName("memory_config")
public class MemoryConfigEntity {

    /** 固定主键：单行配置 */
    @TableId(type = IdType.INPUT)
    private Long id;

    /** 记忆功能总开关：1 开 / 0 关 */
    private Integer enabled;

    /** 每个会话保留的短期对话轮数 */
    private Integer shortTermRounds;

    /** 短期记忆内存缓存空闲过期时间（分钟） */
    private Integer shortTermTtlMinutes;

    /** 非永久长期记忆未访问多少天自动清理 */
    private Integer longTermExpireDays;

    /** 注入上下文时最多取几条短期对话 */
    private Integer contextShortTermLimit;

    /** 注入上下文时最多取几条长期偏好 */
    private Integer contextLongTermLimit;

    /** 注入上下文时最多取几条关键信息 */
    private Integer contextKeyFactLimit;

    /** 注入上下文的字符上限 */
    private Integer contextMaxChars;

    /** 检索相关度阈值（0~100，0 表示不过滤） */
    private Integer retrievalThreshold;

    /** 短期记忆内存缓存最多保留多少个会话 */
    private Integer maxCachedSessions;

    /** 最后修改人 */
    private Long updatedBy;

    /** 最后修改时间 */
    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Integer getEnabled() { return enabled; }
    public void setEnabled(Integer enabled) { this.enabled = enabled; }

    public Integer getShortTermRounds() { return shortTermRounds; }
    public void setShortTermRounds(Integer shortTermRounds) { this.shortTermRounds = shortTermRounds; }

    public Integer getShortTermTtlMinutes() { return shortTermTtlMinutes; }
    public void setShortTermTtlMinutes(Integer shortTermTtlMinutes) { this.shortTermTtlMinutes = shortTermTtlMinutes; }

    public Integer getLongTermExpireDays() { return longTermExpireDays; }
    public void setLongTermExpireDays(Integer longTermExpireDays) { this.longTermExpireDays = longTermExpireDays; }

    public Integer getContextShortTermLimit() { return contextShortTermLimit; }
    public void setContextShortTermLimit(Integer contextShortTermLimit) { this.contextShortTermLimit = contextShortTermLimit; }

    public Integer getContextLongTermLimit() { return contextLongTermLimit; }
    public void setContextLongTermLimit(Integer contextLongTermLimit) { this.contextLongTermLimit = contextLongTermLimit; }

    public Integer getContextKeyFactLimit() { return contextKeyFactLimit; }
    public void setContextKeyFactLimit(Integer contextKeyFactLimit) { this.contextKeyFactLimit = contextKeyFactLimit; }

    public Integer getContextMaxChars() { return contextMaxChars; }
    public void setContextMaxChars(Integer contextMaxChars) { this.contextMaxChars = contextMaxChars; }

    public Integer getRetrievalThreshold() { return retrievalThreshold; }
    public void setRetrievalThreshold(Integer retrievalThreshold) { this.retrievalThreshold = retrievalThreshold; }

    public Integer getMaxCachedSessions() { return maxCachedSessions; }
    public void setMaxCachedSessions(Integer maxCachedSessions) { this.maxCachedSessions = maxCachedSessions; }

    public Long getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(Long updatedBy) { this.updatedBy = updatedBy; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
