package com.recruit.conversation.dto;

import java.util.List;

/**
 * 会话详情：会话基础信息 + 该会话全部消息（按时间正序）。
 */
public class SessionDetailVO {

    private SessionVO session;
    private List<MessageVO> messages;

    public SessionDetailVO() {
    }

    public SessionDetailVO(SessionVO session, List<MessageVO> messages) {
        this.session = session;
        this.messages = messages;
    }

    public SessionVO getSession() { return session; }
    public void setSession(SessionVO session) { this.session = session; }

    public List<MessageVO> getMessages() { return messages; }
    public void setMessages(List<MessageVO> messages) { this.messages = messages; }
}
