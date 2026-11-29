package com.recruit.mcp.registry;

import com.recruit.mcp.model.McpResource;
import com.recruit.mcp.model.McpTool;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MCP 能力注册中心。
 * <p>
 * 通过构造器注入收集容器中所有 {@link McpTool} / {@link McpResource} Bean，
 * 建立 name / uri 到实例的索引。新增能力只需新增一个 Spring Bean，无需修改协议层。
 * 启动时校验重名，避免同一能力被重复注册导致调用歧义。
 */
@Component
public class McpRegistry {

    private final Map<String, McpTool> tools = new LinkedHashMap<>();
    private final Map<String, McpResource> resources = new LinkedHashMap<>();

    public McpRegistry(List<McpTool> toolBeans, List<McpResource> resourceBeans) {
        if (toolBeans != null) {
            for (McpTool tool : toolBeans) {
                McpTool previous = tools.putIfAbsent(tool.name(), tool);
                if (previous != null) {
                    throw new IllegalStateException("MCP 工具名称重复：" + tool.name());
                }
            }
        }
        if (resourceBeans != null) {
            for (McpResource resource : resourceBeans) {
                McpResource previous = resources.putIfAbsent(resource.uri(), resource);
                if (previous != null) {
                    throw new IllegalStateException("MCP 资源 URI 重复：" + resource.uri());
                }
            }
        }
    }

    /** 所有已注册工具（保持 Bean 注入顺序，便于排查） */
    public Collection<McpTool> tools() {
        return Collections.unmodifiableCollection(tools.values());
    }

    /** 按名称查找工具，不存在返回 null */
    public McpTool tool(String name) {
        return name == null ? null : tools.get(name);
    }

    /** 所有已注册资源 */
    public Collection<McpResource> resources() {
        return Collections.unmodifiableCollection(resources.values());
    }

    /** 按 URI 查找资源，不存在返回 null */
    public McpResource resource(String uri) {
        return uri == null ? null : resources.get(uri);
    }
}
