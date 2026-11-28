package com.recruit.agent.dto;

/**
 * Agent 对话结果：本次对话归属的会话 id + 模型最终回复。
 * sessionId 为 null 表示持久化未生效（如数据库不可用），本次对话不落库。
 */
public class ChatResult {

    private final Long sessionId;
    private final String reply;

    public ChatResult(Long sessionId, String reply) {
        this.sessionId = sessionId;
        this.reply = reply;
    }

    public Long getSessionId() { return sessionId; }

    public String getReply() { return reply; }
}
