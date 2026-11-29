package com.recruit.interview.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 手动发起面试邀约请求。
 * <p>
 * 两种发起方式，任选其一：
 * <ul>
 *   <li>按匹配结果：只传 {@code matchId}，简历/岗位/评分自动从匹配结果带出；</li>
 *   <li>按对象选择：传 {@code resumeId + jdId}，可同时传匹配结果 id（可选），评分自动补充。</li>
 * </ul>
 * 时间与地点：
 * <ul>
 *   <li>{@code slots} 为空时沿用系统默认的「未来 3 天 10:00/14:00/16:00」三个时间段；</li>
 *   <li>{@code interviewMode} 默认 ONLINE（视频，自动生成 Jitsi 链接）；ONSITE 时必须传 {@code location}。</li>
 * </ul>
 */
public class InterviewInviteRequest {

    /** 匹配结果 id（可选，传了则优先按匹配结果带出简历/岗位/评分） */
    private Long matchId;

    /** 候选人简历 id（matchId 为空时必填） */
    private Long resumeId;

    /** 招聘岗位 id（matchId 为空时必填） */
    private Long jdId;

    /** 面试方式：ONLINE 视频 / ONSITE 现场，默认 ONLINE */
    private String interviewMode;

    /** 现场面试地点（ONSITE 必填，ONLINE 忽略） */
    private String location;

    /** 给候选人的补充说明（可选，最长 500 字） */
    private String note;

    /** 自定义候选时间段（可选；为空时系统生成默认 3 个时间段） */
    private List<SlotRequest> slots;

    public Long getMatchId() { return matchId; }
    public void setMatchId(Long matchId) { this.matchId = matchId; }

    public Long getResumeId() { return resumeId; }
    public void setResumeId(Long resumeId) { this.resumeId = resumeId; }

    public Long getJdId() { return jdId; }
    public void setJdId(Long jdId) { this.jdId = jdId; }

    public String getInterviewMode() { return interviewMode; }
    public void setInterviewMode(String interviewMode) { this.interviewMode = interviewMode; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }

    public List<SlotRequest> getSlots() { return slots; }
    public void setSlots(List<SlotRequest> slots) { this.slots = slots; }

    /** 自定义时间段：前端直接传 ISO 本地时间（yyyy-MM-ddTHH:mm:ss） */
    public static class SlotRequest {

        private LocalDateTime start;
        private LocalDateTime end;

        public LocalDateTime getStart() { return start; }
        public void setStart(LocalDateTime start) { this.start = start; }

        public LocalDateTime getEnd() { return end; }
        public void setEnd(LocalDateTime end) { this.end = end; }
    }
}
