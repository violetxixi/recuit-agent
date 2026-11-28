package com.recruit.interview.dto;

/**
 * 手动发起面试邀约请求（按匹配结果 id）。
 */
public class InterviewInviteRequest {

    /** 匹配结果 id */
    private Long matchId;

    public Long getMatchId() { return matchId; }
    public void setMatchId(Long matchId) { this.matchId = matchId; }
}
