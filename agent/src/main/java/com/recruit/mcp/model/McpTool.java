package com.recruit.mcp.model;

import java.util.Map;

/**
 * MCP 工具契约。
 * <p>
 * 实现类只要注册为 Spring Bean（{@code @Component}），就会被 {@code McpRegistry} 自动收集，
 * 无需改动协议层代码即可在 tools/list 中出现、通过 tools/call 调用。
 * 这与 MCP 官方 SDK 的"能力注册"思路一致：声明式注册 + 统一分发。
 */
public interface McpTool {

    /** 工具唯一名称（tools/call 的 name 参数），建议小写下划线风格 */
    String name();

    /** 工具说明，会展示给调用方（模型）用于决策 */
    String description();

    /**
     * JSON Schema 描述入参结构，直接原样返回给客户端。
     * 至少包含 {@code type=object}；有参数时补充 properties / required。
     */
    Map<String, Object> inputSchema();

    /**
     * 执行工具。
     *
     * @param arguments 客户端传入的参数对象，未传时为空 Map（不会为 null）
     * @return 工具结果；业务失败请使用 {@link McpToolResult#error(String)}，
     * 协议层会把它转成 isError=true 的 tool result，而不是 JSON-RPC 错误
     */
    McpToolResult call(Map<String, Object> arguments);
}
