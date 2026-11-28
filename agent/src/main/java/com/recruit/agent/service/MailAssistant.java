package com.recruit.agent.service;

import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * Agent 声明式接口（LangChain4j AiServices）。
 * <p>
 * 工具通过 {@code AiServices.builder(MailAssistant.class).tools(mailboxTools)} 绑定：
 * 框架负责把 {@code @Tool} 方法转成工具定义下发、解析模型返回的调用参数、
 * 反射执行工具、把执行结果回填后再次请求模型，直到模型给出最终文本。
 * 因此业务代码里不再需要手写"循环 + switch 分发"。
 * <p>
 * 注意：本接口的实现类由 AiServices 在运行时动态生成，不要用 @Component 注册。
 */
public interface MailAssistant {

    /** 系统提示词（编译期常量，可直接用于 @SystemMessage） */
    String SYSTEM_PROMPT = """
            你是「企业招聘智能体」，可以调用工具访问当前登录用户的邮箱。
            工作规则：
            1. 用户询问邮件列表、筛选邮件、查看邮件内容、标记已读/未读时，必须调用对应工具获取真实数据，禁止编造。
            2. 工具返回 JSON：success=true 时 data 是真实结果；success=false 时请把 message 转述给用户，并给出可操作建议。
            3. 日期筛选统一使用 yyyy-MM-dd 格式。
            4. 回答使用中文，简洁，关键信息分条列出。
            """;

    /** 单轮对话入口：传入用户输入，返回模型最终回复（工具调用由框架自动完成） */
    @SystemMessage(SYSTEM_PROMPT)
    String chat(@UserMessage String prompt);
}
