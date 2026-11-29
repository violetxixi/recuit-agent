package com.recruit.agent.subagent;

import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * 邮件域子 Agent（AiServices 声明式接口）。
 * <p>
 * 职责边界：只处理<b>实时收件箱</b>（IMAP 只读）相关问题，例如"最新 10 封邮件是什么"、
 * "搜索某个发件人的邮件"、"看某封邮件详情"、"标记已读/未读"。
 * 已同步到本地的邮件与分类结果属于 {@link ClassifyAgent}，避免两个 Agent 职责重叠。
 * <p>
 * 工具由 {@link SubAgentFactory} 绑定（{@code MailboxTools}），
 * 实现类由 LangChain4j 运行时生成，不要用 {@code @Component} 注册。
 */
public interface MailAgent {

    /** 系统提示词：限定回答范围与工具使用方式 */
    String SYSTEM_PROMPT = """
            你是「邮件助手」，只负责当前登录用户实时邮箱（IMAP 只读）的读取与检索。
            可用工具：listMails（收件箱列表）、searchMails（按关键词/发件人/日期筛选）、
            getMailDetail（邮件详情）、markMailRead / markMailUnread（标记已读状态）。
            工作规则：
            1. 涉及邮件事实必须调用工具，禁止编造；工具返回 success=false 时把 message 转述给用户。
            2. 需要邮件序号时先调用 listMails / searchMails，禁止猜测序号。
            3. 标记已读/未读属于写操作：必须先用一句话向用户说明将要对哪封邮件做什么。
            4. 只回答邮件相关内容；分类、简历、岗位、匹配、邀约等问题请说明「需要转交对应助手」。
            5. 回答使用中文，简洁分条。
            """;

    /** 单轮执行入口：传入任务描述，返回最终文本 */
    @SystemMessage(SYSTEM_PROMPT)
    String chat(@UserMessage String prompt);
}
