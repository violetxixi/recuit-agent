package com.recruit.conversation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 追加消息请求。
 */
public class MessageAppendRequest {

    @NotBlank(message = "消息角色不能为空")
    @Pattern(regexp = "^(USER|ASSISTANT|SYSTEM|TOOL)$",
            message = "角色只能是 USER / ASSISTANT / SYSTEM / TOOL")
    private String role;

    @NotBlank(message = "消息内容不能为空")
    @Size(max = 60000, message = "消息内容过长")
    private String content;

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
}
