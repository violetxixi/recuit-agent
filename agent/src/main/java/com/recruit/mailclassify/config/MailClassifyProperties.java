package com.recruit.mailclassify.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 邮件自动分类配置，对应 application.yml 中 mail.classify.* 前缀。
 * <p>
 * 判定流程分两级：
 * <ol>
 *   <li><b>规则预筛</b>：命中简历特征（附件名/主题/正文/发件人）时直接给出高置信结论，毫秒级完成；</li>
 *   <li><b>LLM 判定</b>：规则无法明确判定时才调用当前用户激活的模型，并强制 JSON 输出。</li>
 * </ol>
 * 两道关卡都达不到 {@link #confidenceThreshold} 时，邮件转入人工审核队列，不做强制分类。
 */
@ConfigurationProperties(prefix = "mail.classify")
public class MailClassifyProperties {

    /** 是否启用自动分类总开关；关闭时同步完成后不再触发分类 */
    private boolean enabled = true;

    /**
     * 指定邮件分类使用的模型标识（对应 llm_model_config.model_id）。
     * <p>
     * 配置后优先使用该模型（仅当当前用户可见且启用时生效）；
     * 未配置、模型不存在、已停用或对当前用户不可见时，自动回退到当前用户激活的模型。
     * 用于把邮件分类单独切换到多模态/更快的模型，而不影响聊天等其他功能。
     */
    private String modelId;

    /** 置信度阈值：低于该值视为"无法明确判定"，转人工审核（默认 0.75） */
    private double confidenceThreshold = 0.75;

    /** 规则判定为「是简历」所需的最低分数（达到即自动通过，不再调用模型） */
    private double ruleHighConfidence = 0.85;

    /** 规则判定为「非简历」所需的最高分数（不高于该值即自动判定为非简历） */
    private double ruleLowConfidence = 0.15;

    /**
     * 单封邮件 LLM 判定的超时时间（毫秒）。
     * <p>
     * 默认 15s：本地 7B 模型生成判定 JSON 通常需要数秒，2s 会大量超时导致自动通过率偏低；
     * 4 线程 × 15s 仍可支撑约 16 封/分钟，满足 ≥10 封/分钟的并发要求。
     * 超时按"无法判定"转人工，不阻塞同步主流程；如需更快可调小，但自动通过率会下降。
     */
    private long llmTimeoutMs = 15000L;

    /** 送模型的正文最大字符数：控制上下文长度，避免超大邮件拖慢判定 */
    private int maxBodyChars = 4000;

    /** 分类工作线程数：并发处理同步完成后的邮件（默认 4） */
    private int threadPoolSize = 4;

    /** 分类任务队列容量：超出后新邮件直接落"待人工审核"，保证不丢失可追溯性 */
    private int queueCapacity = 500;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public String getModelId() { return modelId; }
    public void setModelId(String modelId) { this.modelId = modelId; }

    public double getConfidenceThreshold() { return confidenceThreshold; }
    public void setConfidenceThreshold(double confidenceThreshold) { this.confidenceThreshold = confidenceThreshold; }

    public double getRuleHighConfidence() { return ruleHighConfidence; }
    public void setRuleHighConfidence(double ruleHighConfidence) { this.ruleHighConfidence = ruleHighConfidence; }

    public double getRuleLowConfidence() { return ruleLowConfidence; }
    public void setRuleLowConfidence(double ruleLowConfidence) { this.ruleLowConfidence = ruleLowConfidence; }

    public long getLlmTimeoutMs() { return llmTimeoutMs; }
    public void setLlmTimeoutMs(long llmTimeoutMs) { this.llmTimeoutMs = llmTimeoutMs; }

    public int getMaxBodyChars() { return maxBodyChars; }
    public void setMaxBodyChars(int maxBodyChars) { this.maxBodyChars = maxBodyChars; }

    public int getThreadPoolSize() { return threadPoolSize; }
    public void setThreadPoolSize(int threadPoolSize) { this.threadPoolSize = threadPoolSize; }

    public int getQueueCapacity() { return queueCapacity; }
    public void setQueueCapacity(int queueCapacity) { this.queueCapacity = queueCapacity; }
}
