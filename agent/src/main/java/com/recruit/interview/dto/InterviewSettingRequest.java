package com.recruit.interview.dto;

/**
 * 面试邀约设置更新请求。
 * <p>
 * 允许只传其中一个字段：未传的字段保留原值（与匹配权重接口的合并语义一致）。
 */
public class InterviewSettingRequest {

    /** 是否开启自动邀约 */
    private Boolean autoInviteEnabled;

    /** 自动邀约触发分数线（0-100） */
    private Integer scoreThreshold;

    public Boolean getAutoInviteEnabled() { return autoInviteEnabled; }
    public void setAutoInviteEnabled(Boolean autoInviteEnabled) { this.autoInviteEnabled = autoInviteEnabled; }

    public Integer getScoreThreshold() { return scoreThreshold; }
    public void setScoreThreshold(Integer scoreThreshold) { this.scoreThreshold = scoreThreshold; }
}
