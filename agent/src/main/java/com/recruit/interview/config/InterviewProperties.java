package com.recruit.interview.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * AI 面试邀约配置（对应 application.yml 中 {@code interview} 前缀）。
 * <p>
 * 这里配置的是「系统默认值」：单个用户可以在 interview_setting 表里覆盖
 * {@code autoInviteEnabled} 与 {@code scoreThreshold}，因此读取时优先使用用户设置，
 * 用户未配置时才回退到本类的默认值。
 */
@ConfigurationProperties(prefix = "interview")
public class InterviewProperties {

    /** 系统默认是否开启自动邀约 */
    private boolean autoInviteEnabled = true;

    /** 系统默认触发分数线：Agent 综合评分 ≥ 该值才自动发起邀约 */
    private int scoreThreshold = 85;

    /** 邮件确认链接有效期（小时） */
    private int confirmTokenTtlHours = 168;

    /** 面试开始前多少分钟正式创建会议并发送提醒 */
    private int meetingAdvanceMinutes = 10;

    /** 会议创建/提醒失败的最大重试次数（含首次执行），默认 3 次 */
    private int maxRetry = 3;

    /** 每次重试的退避间隔（分钟），不足时取最后一个值 */
    private List<Integer> retryBackoffMinutes = new ArrayList<>(List.of(1, 5, 15));

    /** Jitsi Meet 公共实例地址 */
    private String jitsiBaseUrl = "https://meet.jit.si";

    /** 邮件中确认/拒绝链接的站点前缀（需包含 context-path，如 http://localhost:8080/recruit） */
    private String publicBaseUrl = "http://localhost:8080/recruit";

    public boolean isAutoInviteEnabled() { return autoInviteEnabled; }
    public void setAutoInviteEnabled(boolean autoInviteEnabled) { this.autoInviteEnabled = autoInviteEnabled; }

    public int getScoreThreshold() { return scoreThreshold; }
    public void setScoreThreshold(int scoreThreshold) { this.scoreThreshold = scoreThreshold; }

    public int getConfirmTokenTtlHours() { return confirmTokenTtlHours; }
    public void setConfirmTokenTtlHours(int confirmTokenTtlHours) { this.confirmTokenTtlHours = confirmTokenTtlHours; }

    public int getMeetingAdvanceMinutes() { return meetingAdvanceMinutes; }
    public void setMeetingAdvanceMinutes(int meetingAdvanceMinutes) { this.meetingAdvanceMinutes = meetingAdvanceMinutes; }

    public int getMaxRetry() { return maxRetry; }
    public void setMaxRetry(int maxRetry) { this.maxRetry = maxRetry; }

    public List<Integer> getRetryBackoffMinutes() { return retryBackoffMinutes; }
    public void setRetryBackoffMinutes(List<Integer> retryBackoffMinutes) { this.retryBackoffMinutes = retryBackoffMinutes; }

    public String getJitsiBaseUrl() { return jitsiBaseUrl; }
    public void setJitsiBaseUrl(String jitsiBaseUrl) { this.jitsiBaseUrl = jitsiBaseUrl; }

    public String getPublicBaseUrl() { return publicBaseUrl; }
    public void setPublicBaseUrl(String publicBaseUrl) { this.publicBaseUrl = publicBaseUrl; }
}
