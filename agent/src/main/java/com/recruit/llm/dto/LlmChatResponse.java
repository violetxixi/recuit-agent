package com.recruit.llm.dto;

/**
 * 对话接口返回体。
 * <p>
 * sessionId：本次对话所属会话 id（首次对话自动创建；持久化降级时为 null）。
 * reply：模型最终回复文本。
 * 前端拿到 sessionId 后，后续消息带上它即可把多轮对话归入同一会话。
 */
public class LlmChatResponse {

    private Long sessionId;
    private String reply;

    public LlmChatResponse() {
    }

    public LlmChatResponse(Long sessionId, String reply) {
        this.sessionId = sessionId;
        this.reply = reply;
    }

    public Long getSessionId() { return sessionId; }
    public void setSessionId(Long sessionId) { this.sessionId = sessionId; }

    public String getReply() { return reply; }
    public void setReply(String reply) { this.reply = reply; }
}
