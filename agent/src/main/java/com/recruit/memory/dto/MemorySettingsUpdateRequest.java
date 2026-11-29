package com.recruit.memory.dto;

/**
 * 记忆配置修改请求（PUT /memories/config，仅 ROOT）。
 * <p>
 * 字段为 null 表示"不修改该项"，便于前端只提交改动过的字段；
 * 取值范围由 Service 统一校验，非法值直接返回业务错误。
 */
public class MemorySettingsUpdateRequest {

    /** 记忆功能总开关（true 开启 / false 关闭检索与捕获） */
    private Boolean enabled;
    /** 每个会话保留最近多少轮短期对话（1~100） */
    private Integer shortTermRounds;
    /** 短期记忆内存缓存空闲过期时间，分钟（1~10080，即最长 7 天） */
    private Integer shortTermTtlMinutes;
    /** 非永久长期记忆未访问过期天数（1~3650） */
    private Integer longTermExpireDays;
    /** 注入上下文时最多取几条短期对话（1~50） */
    private Integer contextShortTermLimit;
    /** 注入上下文时最多取几条长期偏好（1~50） */
    private Integer contextLongTermLimit;
    /** 注入上下文时最多取几条关键信息（1~50） */
    private Integer contextKeyFactLimit;
    /** 注入上下文字符上限（200~20000） */
    private Integer contextMaxChars;
    /** 检索相关度阈值（0~100，0 表示不过滤） */
    private Integer retrievalThreshold;
    /** 短期记忆内存缓存最多保留多少个会话（10~2000） */
    private Integer maxCachedSessions;

    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }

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
}
