package com.recruit.conversation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 更新消息内容请求。
 */
public class MessageUpdateRequest {

    @NotBlank(message = "消息内容不能为空")
    @Size(max = 60000, message = "消息内容过长")
    private String content;

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
}
