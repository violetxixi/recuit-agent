package com.recruit.interview.ai.dto;

/**
 * 候选人提交回答请求体。
 */
public class AiInterviewAnswerRequest {

    /** 候选人本轮回答（纯文本，长度上限由配置 interview.ai.answer-max-length 控制） */
    private String answer;

    public String getAnswer() { return answer; }
    public void setAnswer(String answer) { this.answer = answer; }
}
