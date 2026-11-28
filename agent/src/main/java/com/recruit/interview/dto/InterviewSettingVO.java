package com.recruit.interview.dto;

/**
 * 面试邀约设置返回结构。
 * <p>
 * defaultScoreThreshold 为系统默认分数线，方便前端在用户未自定义时展示与回填。
 */
public class InterviewSettingVO {

    private Boolean autoInviteEnabled;

    private Integer scoreThreshold;

    /** 系统默认分数线（来自 application.yml） */
    private Integer defaultScoreThreshold;

    public InterviewSettingVO() {
    }

    public InterviewSettingVO(Boolean autoInviteEnabled, Integer scoreThreshold, Integer defaultScoreThreshold) {
        this.autoInviteEnabled = autoInviteEnabled;
        this.scoreThreshold = scoreThreshold;
        this.defaultScoreThreshold = defaultScoreThreshold;
    }

    public Boolean getAutoInviteEnabled() { return autoInviteEnabled; }
    public void setAutoInviteEnabled(Boolean autoInviteEnabled) { this.autoInviteEnabled = autoInviteEnabled; }

    public Integer getScoreThreshold() { return scoreThreshold; }
    public void setScoreThreshold(Integer scoreThreshold) { this.scoreThreshold = scoreThreshold; }

    public Integer getDefaultScoreThreshold() { return defaultScoreThreshold; }
    public void setDefaultScoreThreshold(Integer defaultScoreThreshold) { this.defaultScoreThreshold = defaultScoreThreshold; }
}
