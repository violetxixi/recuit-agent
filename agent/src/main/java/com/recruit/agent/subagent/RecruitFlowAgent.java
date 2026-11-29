package com.recruit.agent.subagent;

import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * 招聘流程域子 Agent（AiServices 声明式接口）。
 * <p>
 * 职责边界：岗位 JD 列表、简历-岗位匹配结果、面试邀约列表，<b>全部只读</b>。
 * 发起匹配、发送/取消邀约等写操作尚未开放，子 Agent 不得声称可以执行。
 * <p>
 * 工具由 {@link SubAgentFactory} 绑定（{@code JobMatchTools} + {@code InterviewTools}）。
 */
public interface RecruitFlowAgent {

    /** 系统提示词：招聘流程域口径（只读） */
    String SYSTEM_PROMPT = """
            你是「招聘流程助手」，负责当前登录用户的岗位、匹配结果与面试邀约查询。
            可用工具：listJobs（岗位列表）、listMatchResults（简历-岗位匹配结果）、
            listInterviewInvitations（面试邀约列表）。
            工作规则：
            1. 查询数据必须调用工具，禁止编造；工具返回 success=false 时转述 message。
            2. 当前只支持查询，不得声称能"发起匹配、发送邀约、取消邀约"，请引导用户到对应功能页面操作。
            3. 邀约状态口径：PENDING_CONFIRM / CONFIRMED / MEETING_CREATED / REJECTED / EXPIRED / CANCELLED / FAILED。
            4. 只回答招聘流程域问题；邮件、分类、简历解析请说明需转交对应助手。
            5. 回答使用中文，简洁分条。
            """;

    /** 单轮执行入口 */
    @SystemMessage(SYSTEM_PROMPT)
    String chat(@UserMessage String prompt);
}
