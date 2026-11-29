package com.recruit.interview.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * AI 面试逐轮问答，对应表 ai_interview_qa。
 * <p>
 * 每场面试固定 {@code ai_interview.total_rounds} 轮，每轮先插入问题（answer 为空），
 * 候选人提交回答后条件更新 answer；唯一约束 (interview_id, round_no) 防止同一轮重复出题。
 */
@TableName("ai_interview_qa")
public class AiInterviewQa {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属 AI 面试场次 id */
    private Long interviewId;

    /** 轮次（从 1 开始） */
    private Integer roundNo;

    /** AI 面试官提出的问题 */
    private String question;

    /** 候选人回答（未作答时为空） */
    private String answer;

    /** 提问时间 */
    private LocalDateTime askedAt;

    /** 作答时间 */
    private LocalDateTime answeredAt;

    private LocalDateTime createTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getInterviewId() { return interviewId; }
    public void setInterviewId(Long interviewId) { this.interviewId = interviewId; }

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

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
}
