package com.recruit.llm.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 对话请求体：用当前激活模型发一条消息。
 * <p>
 * sessionId 可选：为空时后端自动新建会话并返回 sessionId；
 * 传入时把本次消息追加到该会话（仅允许本人会话）。
 */
public class LlmChatRequest {

    @NotBlank(message = "消息内容不能为空")
    private String prompt;

    /** 目标会话 id；首次对话不传 */
    private Long sessionId;

    public String getPrompt() { return prompt; }
    public void setPrompt(String prompt) { this.prompt = prompt; }

    public Long getSessionId() { return sessionId; }
    public void setSessionId(Long sessionId) { this.sessionId = sessionId; }
}
