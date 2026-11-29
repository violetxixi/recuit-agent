package com.recruit.personaltool.support;

/**
 * 个人工具处理器：按工具类型分发真正的外部调用逻辑。
 * <p>
 * 处理器只负责"怎么调"，参数校验、确认门禁、超时、日志、错误归一化
 * 统一由 {@link PersonalToolDispatcher} 负责。
 */
public interface PersonalToolHandler {

    /** 对应 personal_tool.tool_type：HTTP / MCP / FUNCTION */
    String type();

    /**
     * 执行调用，返回可直接序列化给模型的结果对象。
     *
     * @param execution 已解密凭据、已校验参数的执行上下文
     * @throws com.recruit.common.BusinessException 可预期的失败（地址非法、远端报错等）
     */
    Object execute(PersonalToolExecution execution);
}
