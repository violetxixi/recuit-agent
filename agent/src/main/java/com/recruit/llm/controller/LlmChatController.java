package com.recruit.llm.controller;

import com.recruit.common.Result;
import com.recruit.llm.dto.LlmChatRequest;
import com.recruit.llm.dto.LlmChatResponse;
import com.recruit.llm.service.LlmModelService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * LLM 对话调用接口（验证调用链路用，同步返回）。
 * 路径前缀（含 context-path）：/recruit/llm
 */
@RestController
@RequestMapping("/llm")
public class LlmChatController {

    private final LlmModelService service;

    public LlmChatController(LlmModelService service) {
        this.service = service;
    }

    /** 用当前激活模型发一条消息；返回 { sessionId, reply }，sessionId 用于多轮归属同一会话 */
    @PostMapping("/chat")
    public Result<LlmChatResponse> chat(@Valid @RequestBody LlmChatRequest request) {
        return Result.success(service.chat(request));
    }
}
