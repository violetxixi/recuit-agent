package com.recruit.conversation.dto;

import jakarta.validation.constraints.Size;

/**
 * 新增会话请求。
 * <p>
 * title 为空时默认「新会话」；content 非空时作为该会话的第一条 USER 消息写入。
 */
public class ConversationCreateRequest {

    @Size(max = 128, message = "标题最长 128 个字符")
    private String title;

    @Size(max = 60000, message = "初始消息过长")
    private String content;

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
}
