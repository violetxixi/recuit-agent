package com.recruit.mailclassify.dto;

/**
 * 人工审核请求：确认该邮件是否为简历类邮件。
 */
public class ReviewRequest {

    /** true=是简历 false=非简历 */
    private Boolean isResume;

    public Boolean getIsResume() { return isResume; }
    public void setIsResume(Boolean isResume) { this.isResume = isResume; }
}
