package com.recruit.tool.support;

/**
 * 工具启用开关。
 * <p>
 * 所有聊天 Agent 工具（无论走 {@link AgentToolExecutor} 还是工具类自身的执行包装）
 * 都必须在执行入口调用本接口，确保 {@code agent_tool.enabled} 对工具的真正可调用状态生效，
 * 不存在"停用了但仍能执行"的旁路。
 */
public interface ToolSwitch {

    /**
     * @param toolCode 工具编码（= {@code @Tool(name)}）
     * @return true=启用；未在 agent_tool 中登记时默认启用
     */
    boolean isEnabled(String toolCode);
}
