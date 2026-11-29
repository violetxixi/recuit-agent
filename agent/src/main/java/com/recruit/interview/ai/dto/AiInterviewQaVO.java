package com.recruit.interview.ai.dto;

import java.time.LocalDateTime;

/**
 * AI 面试单轮问答视图对象（管理端与候选人端共用）。
 */
public class AiInterviewQaVO {

    /** 轮次（从 1 开始） */
    private Integer roundNo;

    /** AI 面试官提出的问题 */
    private String question;

    /** 候选人回答（未作答时为 null） */
    private String answer;

    /** 提问时间 */
    private LocalDateTime askedAt;

    /** 作答时间 */
    private LocalDateTime answeredAt;

    public Integer getRoundNo() { return roundNo; }
    public void setRoundNo(Integer roundNo) { this.roundNo = roundNo; }

    public String getQuestion() { return question; }
    public void setQuestion(String question) { this.question = question; }

    public String getAnswer() { return answer; }
    public void setAnswer(String answer) { this.answer = answer; }

    public LocalDateTime getAskedAt() { return askedAt; }
    public void setAskedAt(LocalDateTime askedAt) { this.askedAt = askedAt; }

    public LocalDateTime getAnsweredAt() { return answeredAt; }
    public void setAnsweredAt(LocalDateTime answeredAt) { this.answeredAt = answeredAt; }
}
