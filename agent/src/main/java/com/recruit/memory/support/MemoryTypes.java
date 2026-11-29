package com.recruit.memory.support;

/**
 * 记忆类型常量（与 agent_memory.memory_type 列值严格一致）。
 * <p>
 * 用常量类而不是枚举：数据库与前端都以字符串交互，避免枚举序列化差异；
 * 类型校验统一走 {@link #isValid(String)}。
 */
public final class MemoryTypes {

    private MemoryTypes() {
    }

    /** 短期对话上下文记忆（按会话保留最近 N 轮） */
    public static final String SHORT_TERM = "SHORT_TERM";

    /** 长期用户偏好记忆（非永久记录 90 天未访问自动清理） */
    public static final String LONG_TERM = "LONG_TERM";

    /** 关键信息提取记忆（姓名/邮箱/手机号/岗位/公司等事实） */
    public static final String KEY_FACT = "KEY_FACT";

    /** 当前任务工作记忆（P4）：每个会话一条，记录最近任务与结果，供下一轮继续 */
    public static final String WORKING = "WORKING";

    /** 是否为合法记忆类型 */
    public static boolean isValid(String type) {
        return SHORT_TERM.equals(type) || LONG_TERM.equals(type)
                || KEY_FACT.equals(type) || WORKING.equals(type);
    }
}
