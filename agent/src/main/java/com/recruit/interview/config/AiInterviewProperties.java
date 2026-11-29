package com.recruit.interview.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * AI 面试官配置（对应 application.yml 中 {@code interview.ai} 前缀）。
 * <p>
 * 与面试邀约配置（{@link InterviewProperties}）分离：邀约侧关注「确认 / 会议 / 邮件」，
 * 本类只关注「候选人在线文本面试」的轮数、链接有效期与回答长度限制。
 */
@ConfigurationProperties(prefix = "interview.ai")
public class AiInterviewProperties {

    /** 固定提问轮数：达到后自动结束并生成评分报告（最少 1 轮，最多 20 轮） */
    private int totalRounds = 6;

    /** 候选人面试链接有效期（小时），过期后链接失效且不可继续作答 */
    private int tokenTtlHours = 24;

    /** 单次回答的最大字数 */
    private int answerMaxLength = 2000;

    public int getTotalRounds() { return totalRounds; }
    public void setTotalRounds(int totalRounds) { this.totalRounds = totalRounds; }

    public int getTokenTtlHours() { return tokenTtlHours; }
    public void setTokenTtlHours(int tokenTtlHours) { this.tokenTtlHours = tokenTtlHours; }

    public int getAnswerMaxLength() { return answerMaxLength; }
    public void setAnswerMaxLength(int answerMaxLength) { this.answerMaxLength = answerMaxLength; }
}
