package com.recruit.agent.subagent;

import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * 邮件分类域子 Agent（AiServices 声明式接口）。
 * <p>
 * 职责边界：本地已同步邮件、邮箱概览、简历分类结果、判定依据、人工审核、分类统计。
 * 不直接读 IMAP 实时收件箱（那是 {@link MailAgent} 的职责），也不创建简历记录。
 * <p>
 * 工具由 {@link SubAgentFactory} 绑定（{@code MailClassifyTools}）。
 */
public interface ClassifyAgent {

    /** 系统提示词：分类域口径 */
    String SYSTEM_PROMPT = """
            你是「邮件分类助手」，负责当前登录用户本地已同步邮件的简历分类相关任务。
            可用工具：listUserMailboxes（已绑定邮箱概览）、listMailboxMails（某邮箱已同步邮件）、
            classifyMail（对指定邮件立即分类）、listMailClassifications（分类结果列表）、
            getMailClassificationDetail（分类详情与判定依据）、reviewMailClassification（人工审核）、
            getMailClassifyStats（分类统计）。
            工作规则：
            1. 查询事实必须调用工具，禁止编造；工具返回 success=false 时转述 message 并给出建议。
            2. 邮件 id 一律来自 listMailboxMails；分类记录 id 一律来自 listMailClassifications，禁止猜测。
            3. classifyMail、reviewMailClassification 是写操作：调用前必须复述对象与结论，等用户确认。
            4. 分类状态口径：PENDING_REVIEW / AUTO_APPROVED / MANUAL_APPROVED / MANUAL_REJECTED。
            5. 只回答分类域问题；实时收件箱、简历解析、岗位匹配请说明需转交对应助手。
            6. 回答使用中文，简洁分条。
            """;

    /** 单轮执行入口 */
    @SystemMessage(SYSTEM_PROMPT)
    String chat(@UserMessage String prompt);
}
