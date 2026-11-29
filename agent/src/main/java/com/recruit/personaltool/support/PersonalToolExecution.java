package com.recruit.personaltool.support;

import com.recruit.personaltool.entity.PersonalTool;

import java.util.Map;

/**
 * 一次个人工具调用的执行上下文。
 * <p>
 * 敏感凭据在进入处理器前已由调度层解密，处理器不直接接触数据库与密文；
 * MCP 工具额外携带已校验归属的服务器连接信息。
 */
public class PersonalToolExecution {

    private final Long userId;
    private final PersonalTool tool;
    private final Map<String, Object> args;
    private final String secret;
    private final McpServerConnection mcpServer;

    public PersonalToolExecution(Long userId, PersonalTool tool, Map<String, Object> args,
                                 String secret, McpServerConnection mcpServer) {
        this.userId = userId;
        this.tool = tool;
        this.args = args;
        this.secret = secret;
        this.mcpServer = mcpServer;
    }

    public Long getUserId() { return userId; }
    public PersonalTool getTool() { return tool; }
    public Map<String, Object> getArgs() { return args; }
    public String getSecret() { return secret; }
    public McpServerConnection getMcpServer() { return mcpServer; }
}
