package com.recruit.mcp.model;

/**
 * 工具执行结果。
 * <p>
 * MCP 规范中，工具自身的业务失败（如参数非法、下游异常）应作为
 * {@code tools/call} 的正常返回，并设置 {@code isError=true}，
 * 而不是抛 JSON-RPC 协议错误——这样模型能看到错误文本并自行纠错。
 *
 * @param text    返回给客户端的文本内容（content[0].text）
 * @param isError 是否为业务错误
 */
public record McpToolResult(String text, boolean isError) {

    /** 成功结果 */
    public static McpToolResult ok(String text) {
        return new McpToolResult(text == null ? "" : text, false);
    }

    /** 业务错误（仍属于 tools/call 的正常返回） */
    public static McpToolResult error(String text) {
        return new McpToolResult(text == null ? "" : text, true);
    }
}
