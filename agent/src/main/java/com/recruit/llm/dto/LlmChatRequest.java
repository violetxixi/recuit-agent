package com.recruit.llm.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

/**
 * 对话请求体：用当前激活模型发一条消息。
 * <p>
 * sessionId 可选：为空时后端自动新建会话并返回 sessionId；
 * 传入时把本次消息追加到该会话（仅允许本人会话）。
 * attachmentIds 可选：先通过 /llm/attachments 上传，后端把附件文本注入模型上下文。
 */
public class LlmChatRequest {

    @NotBlank(message = "消息内容不能为空")
    private String prompt;

    /** 目标会话 id；首次对话不传 */
    private Long sessionId;

    /** 本轮携带的聊天附件 id（上传接口返回） */
    private List<Long> attachmentIds;

    public String getPrompt() { return prompt; }
    public void setPrompt(String prompt) { this.prompt = prompt; }

    public Long getSessionId() { return sessionId; }
    public void setSessionId(Long sessionId) { this.sessionId = sessionId; }

    public List<Long> getAttachmentIds() { return attachmentIds; }
    public void setAttachmentIds(List<Long> attachmentIds) { this.attachmentIds = attachmentIds; }
}
