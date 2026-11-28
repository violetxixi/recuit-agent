package com.recruit.resume.service;

import com.recruit.common.BusinessException;
import com.recruit.llm.entity.LlmModelConfig;
import com.recruit.llm.service.ChatModelFactory;
import com.recruit.llm.service.LlmModelService;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Base64;
import java.util.List;

/**
 * 图片简历识别：借助当前用户激活的多模态模型把图片转成文本。
 * <p>
 * 流程：图片字节 → Base64 → 组装图文消息（TextContent + ImageContent）→ 调模型 → 取纯文本。
 * 识别出的文本随后交给 {@code ResumeRuleParser} 走与 PDF/Word 完全一样的规则解析。
 * <p>
 * 模型不支持视觉能力时会抛异常，由上层把简历标记为 FAILED，并允许人工录入修正。
 */
@Component
public class ResumeImageRecognizer {

    private static final Logger log = LoggerFactory.getLogger(ResumeImageRecognizer.class);

    /** 识别提示词：要求逐字转写，禁止总结/编造，保证后续规则解析的输入质量 */
    private static final String PROMPT = """
            你是简历文字识别助手。请把这张简历图片中的全部文字完整、逐行转写为纯文本。
            要求：
            1. 保持原始阅读顺序，不要总结、不要翻译、不要添加任何解释；
            2. 表格用换行分隔字段，保留“姓名、电话、邮箱、学历、院校、工作经历、技能”等原始标题；
            3. 只输出识别到的文本，不要输出 Markdown 代码块。
            """;

    private final LlmModelService llmModelService;
    private final ChatModelFactory chatModelFactory;

    public ResumeImageRecognizer(LlmModelService llmModelService, ChatModelFactory chatModelFactory) {
        this.llmModelService = llmModelService;
        this.chatModelFactory = chatModelFactory;
    }

    /**
     * 识别图片中的简历文本。
     *
     * @param imageBytes 图片二进制
     * @param mimeType   image/jpeg 或 image/png
     * @return 模型输出的纯文本
     */
    public String recognize(byte[] imageBytes, String mimeType) {
        if (imageBytes == null || imageBytes.length == 0) {
            throw new BusinessException("图片内容为空");
        }
        // 取当前用户激活模型（无激活则回退系统默认共享模型）
        LlmModelConfig config = llmModelService.getCurrent();
        ChatModel model = chatModelFactory.build(config);

        String base64 = Base64.getEncoder().encodeToString(imageBytes);
        UserMessage message = UserMessage.from(
                TextContent.from(PROMPT),
                ImageContent.from(base64, mimeType));

        try {
            ChatResponse response = model.chat(List.<ChatMessage>of(message));
            String text = response == null || response.aiMessage() == null ? null : response.aiMessage().text();
            if (text == null || text.isBlank()) {
                throw new BusinessException("模型未返回简历文本，请确认模型支持图片理解");
            }
            log.info("图片简历识别完成 modelId={}, chars={}", config.getModelId(), text.length());
            return text;
        } catch (BusinessException e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("图片简历识别失败 modelId={}: {}", config.getModelId(), e.getMessage());
            throw new BusinessException("图片识别失败：当前模型可能不支持图片理解，请切换多模态模型或人工录入");
        }
    }
}
