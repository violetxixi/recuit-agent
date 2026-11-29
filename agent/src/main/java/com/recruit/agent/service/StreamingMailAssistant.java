package com.recruit.agent.service;

import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.TokenStream;
import dev.langchain4j.service.UserMessage;

/**
 * 流式版 Agent 助手：与 {@link MailAssistant} 共用系统提示词和邮箱工具，
 * 区别是返回 {@link TokenStream}，由调用方逐 token 推送给前端（SSE）。
 * <p>
 * 工具调用由 LangChain4j AiServices 在流式模式下自动执行，调用方只需消费最终文本。
 */
public interface StreamingMailAssistant {

    @SystemMessage(MailAssistant.SYSTEM_PROMPT)
    TokenStream chat(@UserMessage String prompt);
}
