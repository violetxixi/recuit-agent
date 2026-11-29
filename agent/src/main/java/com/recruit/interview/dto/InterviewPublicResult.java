package com.recruit.interview.dto;

import java.time.LocalDateTime;

/**
 * 候选人在邮件中确认/拒绝邀约后的结果（用于渲染匿名结果页）。
 * <p>
 * 该结构不包含任何敏感令牌，仅用于给候选人展示「确认成功 / 已拒绝 / 链接失效」等提示。
 */
public class InterviewPublicResult {

    private boolean success;

    private String title;

    private String message;

    /** 确认成功时展示面试时间 */
    private LocalDateTime scheduledStart;

    private LocalDateTime scheduledEnd;

    /** 确认成功时展示会议链接（线上） */
    private String meetingUrl;

    /** 确认成功时展示面试地点（现场） */
    private String location;

    /** 面试方式：ONLINE / ONSITE */
    private String interviewMode;

    public InterviewPublicResult() {
    }

    public static InterviewPublicResult ok(String title, String message) {
        InterviewPublicResult result = new InterviewPublicResult();
        result.success = true;
        result.title = title;
        result.message = message;
        return result;
    }

    public static InterviewPublicResult fail(String title, String message) {
        InterviewPublicResult result = new InterviewPublicResult();
        result.success = false;
        result.title = title;
        result.message = message;
        return result;
    }

    public boolean isSuccess() { return success; }
    public void setSuccess(boolean success) { this.success = success; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public LocalDateTime getScheduledStart() { return scheduledStart; }
    public void setScheduledStart(LocalDateTime scheduledStart) { this.scheduledStart = scheduledStart; }

    public LocalDateTime getScheduledEnd() { return scheduledEnd; }
    public void setScheduledEnd(LocalDateTime scheduledEnd) { this.scheduledEnd = scheduledEnd; }

    public String getMeetingUrl() { return meetingUrl; }
    public void setMeetingUrl(String meetingUrl) { this.meetingUrl = meetingUrl; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public String getInterviewMode() { return interviewMode; }
    public void setInterviewMode(String interviewMode) { this.interviewMode = interviewMode; }
}
