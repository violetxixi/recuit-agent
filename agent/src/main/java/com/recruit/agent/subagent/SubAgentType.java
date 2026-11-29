package com.recruit.agent.subagent;

/**
 * 业务子 Agent 类型。
 * <p>
 * 多 Agent 体系按「业务域」拆分：每个子 Agent 只绑定自己域内的工具，
 * 由主 Agent 通过 agent-as-tool 方式委派（见 {@code com.recruit.agent.tool.AgentDelegationTools}）。
 * 拆分依据：
 * <ul>
 *   <li>{@link #MAIL}：实时邮箱读取（IMAP 只读），回答"收件箱里有什么"；</li>
 *   <li>{@link #CLASSIFY}：本地已同步邮件 + 简历分类结果 + 人工审核；</li>
 *   <li>{@link #RESUME}：简历解析、字段修正、邮件附件入库、异步任务状态；</li>
 *   <li>{@link #RECRUIT_FLOW}：岗位 JD、匹配结果、面试邀约（只读）。</li>
 * </ul>
 * 类型编码用于日志与工具返回值，保持稳定，不随展示名变化。
 */
public enum SubAgentType {

    /** 邮件域：实时收件箱读取与检索 */
    MAIL("mail", "邮件助手"),
    /** 分类域：邮件分类结果、判定依据、人工审核 */
    CLASSIFY("classify", "邮件分类助手"),
    /** 简历域：简历查询、重新解析、字段修正、附件入库 */
    RESUME("resume", "简历助手"),
    /** 招聘流程域：岗位、匹配、面试邀约（只读） */
    RECRUIT_FLOW("recruit_flow", "招聘流程助手");

    private final String code;
    private final String label;

    SubAgentType(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }
}
