package com.recruit.personaltool.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 个人工具扩展模块配置，对应 application.yml 中 personal-tool.* 前缀。
 * <p>
 * 关键约束：
 * <ul>
 *   <li>{@link #maxToolsPerUser}：单个用户最多可创建多少个个人工具，防止无限膨胀；</li>
 *   <li>{@link #maxExposedTools}：单轮对话最多下发多少个个人工具给模型，避免挤占上下文；</li>
 *   <li>{@link #allowPrivateNetwork}：默认禁止调用内网/回环地址，降低 SSRF 风险；</li>
 *   <li>超时与响应体大小上限：防止慢接口/超大响应拖垮对话线程。</li>
 * </ul>
 */
@ConfigurationProperties(prefix = "personal-tool")
public class PersonalToolProperties {

    /** 单用户最多创建的个人工具数量 */
    private int maxToolsPerUser = 50;

    /** 单轮对话最多下发给模型的个人工具数量 */
    private int maxExposedTools = 20;

    /** 是否允许访问内网/回环地址（本地调试 MCP 时可临时打开，生产必须关闭） */
    private boolean allowPrivateNetwork = false;

    /** 未显式配置超时的个人工具默认超时（毫秒） */
    private int defaultTimeoutMs = 15000;

    /** 单个工具允许配置的最大超时（毫秒） */
    private int maxTimeoutMs = 120000;

    /** 单次调用允许读取的最大响应体（字节），超出直接失败，避免内存被打爆 */
    private int maxResponseBytes = 1048576;

    /** 是否记录个人工具调用日志 */
    private boolean callLogEnabled = true;

    /** 个人工具启用状态缓存时间（毫秒）：减少每轮对话都查一次库 */
    private long cacheTtlMs = 10000;

    public int getMaxToolsPerUser() { return maxToolsPerUser; }
    public void setMaxToolsPerUser(int maxToolsPerUser) { this.maxToolsPerUser = maxToolsPerUser; }

    public int getMaxExposedTools() { return maxExposedTools; }
    public void setMaxExposedTools(int maxExposedTools) { this.maxExposedTools = maxExposedTools; }

    public boolean isAllowPrivateNetwork() { return allowPrivateNetwork; }
    public void setAllowPrivateNetwork(boolean allowPrivateNetwork) { this.allowPrivateNetwork = allowPrivateNetwork; }

    public int getDefaultTimeoutMs() { return defaultTimeoutMs; }
    public void setDefaultTimeoutMs(int defaultTimeoutMs) { this.defaultTimeoutMs = defaultTimeoutMs; }

    public int getMaxTimeoutMs() { return maxTimeoutMs; }
    public void setMaxTimeoutMs(int maxTimeoutMs) { this.maxTimeoutMs = maxTimeoutMs; }

    public int getMaxResponseBytes() { return maxResponseBytes; }
    public void setMaxResponseBytes(int maxResponseBytes) { this.maxResponseBytes = maxResponseBytes; }

    public boolean isCallLogEnabled() { return callLogEnabled; }
    public void setCallLogEnabled(boolean callLogEnabled) { this.callLogEnabled = callLogEnabled; }

    public long getCacheTtlMs() { return cacheTtlMs; }
    public void setCacheTtlMs(long cacheTtlMs) { this.cacheTtlMs = cacheTtlMs; }
}
