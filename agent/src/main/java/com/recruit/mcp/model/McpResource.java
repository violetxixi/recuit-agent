package com.recruit.mcp.model;

/**
 * MCP 资源契约（Resources）。
 * <p>
 * 资源以 URI 标识，客户端通过 resources/list 发现、resources/read 读取。
 * 适合暴露只读上下文，如服务说明、配置快照、文档片段等。
 * 实现类注册为 Spring Bean 后由 {@code McpRegistry} 自动收集。
 */
public interface McpResource {

    /** 资源唯一 URI，例如 mcp://server/info */
    String uri();

    /** 资源展示名 */
    String name();

    /** 资源说明 */
    String description();

    /** MIME 类型，例如 application/json、text/markdown */
    String mimeType();

    /** 读取资源内容（文本形式）；读取失败可抛运行时异常，协议层会转为内部错误 */
    String read();
}
