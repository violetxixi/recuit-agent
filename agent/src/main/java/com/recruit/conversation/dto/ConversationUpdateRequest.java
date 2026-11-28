package com.recruit.conversation.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 更新会话请求：标题与状态至少传一个。
 */
public class ConversationUpdateRequest {

    @Size(max = 128, message = "标题最长 128 个字符")
    private String title;

    @Pattern(regexp = "^(ACTIVE|ARCHIVED)$", message = "状态只能是 ACTIVE 或 ARCHIVED")
    private String status;

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
