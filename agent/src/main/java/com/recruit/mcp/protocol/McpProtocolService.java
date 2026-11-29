package com.recruit.mcp.protocol;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.recruit.mcp.config.McpServerProperties;
import com.recruit.mcp.model.McpResource;
import com.recruit.mcp.model.McpTool;
import com.recruit.mcp.model.McpToolResult;
import com.recruit.mcp.registry.McpRegistry;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * MCP 协议核心：JSON-RPC 2.0 方法分发与结果构造。
 * <p>
 * 这里只处理"协议语义"，不关心 HTTP 细节（会话、SSE、状态码由
 * {@code com.recruit.mcp.controller.McpController} 负责），职责边界清晰，便于单测。
 * <p>
 * 已实现的 MCP 方法：
 * <ul>
 *   <li>initialize / ping</li>
 *   <li>tools/list、tools/call</li>
 *   <li>resources/list、resources/templates/list、resources/read</li>
 *   <li>prompts/list（返回空列表，保证客户端探测不报错）</li>
 *   <li>logging/setLevel（接受并忽略，部分客户端初始化时会调用）</li>
 * </ul>
 * 未知方法返回 JSON-RPC -32601；参数错误 -32602；内部异常 -32603；
 * 资源不存在按 MCP 约定返回 -32002。
 */
@Service
public class McpProtocolService {

    /** 服务端支持的协议版本；客户端请求的版本在此集合内则按客户端版本响应 */
    private static final Set<String> SUPPORTED_PROTOCOL_VERSIONS =
            Set.of("2024-11-05", "2025-03-26", "2025-06-18");

    private static final int INVALID_REQUEST = -32600;
    private static final int METHOD_NOT_FOUND = -32601;
    private static final int INVALID_PARAMS = -32602;
    private static final int INTERNAL_ERROR = -32603;
    /** MCP 约定的资源不存在错误码 */
    private static final int RESOURCE_NOT_FOUND = -32002;

    private final McpRegistry registry;
    private final McpServerProperties properties;
    private final ObjectMapper objectMapper;

    public McpProtocolService(McpRegistry registry, McpServerProperties properties, ObjectMapper objectMapper) {
        this.registry = registry;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /**
     * 处理一条 JSON-RPC 请求（必须带 id）。
     * 通知（无 id）由 Controller 直接返回 202，不进入这里。
     */
    public JsonNode dispatch(JsonNode message) {
        JsonNode id = message.get("id");
        if (!"2.0".equals(message.path("jsonrpc").asText())) {
            return error(id, INVALID_REQUEST, "仅支持 JSON-RPC 2.0");
        }
        String method = message.path("method").asText("");
        if (method.isBlank()) {
            return error(id, INVALID_REQUEST, "缺少 method 字段");
        }
        JsonNode params = message.path("params");
        try {
            return switch (method) {
                case "initialize" -> success(id, initializeResult(params));
                case "ping" -> success(id, Map.of());
                case "tools/list" -> success(id, toolsList());
                case "tools/call" -> toolsCall(id, params);
                case "resources/list" -> success(id, resourcesList());
                case "resources/templates/list" -> success(id, Map.of("resourceTemplates", List.of()));
                case "resources/read" -> resourcesRead(id, params);
                case "prompts/list" -> success(id, Map.of("prompts", List.of()));
                case "logging/setLevel" -> success(id, Map.of());
                default -> error(id, METHOD_NOT_FOUND, "不支持的方法：" + method);
            };
        } catch (Exception e) {
            return error(id, INTERNAL_ERROR, "服务内部错误：" + e.getMessage());
        }
    }

    /** 构造标准 JSON-RPC 错误响应（Controller 处理 HTTP 层错误时复用） */
    public JsonNode error(JsonNode id, int code, String message) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("jsonrpc", "2.0");
        node.set("id", id == null || id.isMissingNode() ? NullNode.getInstance() : id);
        ObjectNode error = node.putObject("error");
        error.put("code", code);
        error.put("message", message == null ? "" : message);
        return node;
    }

    // ==================== 各方法实现 ====================

    /**
     * initialize：返回协议版本、能力声明与服务信息。
     * 协议版本协商遵循 MCP 规范：客户端版本受支持则原样返回，否则返回服务端最新版本。
     */
    private Map<String, Object> initializeResult(JsonNode params) {
        String requested = params.path("protocolVersion").asText("");
        String negotiated = SUPPORTED_PROTOCOL_VERSIONS.contains(requested)
                ? requested : properties.getProtocolVersion();

        Map<String, Object> capabilities = new LinkedHashMap<>();
        capabilities.put("tools", Map.of("listChanged", false));
        capabilities.put("resources", Map.of("subscribe", false, "listChanged", false));

        Map<String, Object> serverInfo = new LinkedHashMap<>();
        serverInfo.put("name", properties.getName());
        serverInfo.put("version", properties.getVersion());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("protocolVersion", negotiated);
        result.put("capabilities", capabilities);
        result.put("serverInfo", serverInfo);
        result.put("instructions", properties.getInstructions());
        return result;
    }

    private Map<String, Object> toolsList() {
        List<Map<String, Object>> tools = new ArrayList<>();
        for (McpTool tool : registry.tools()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", tool.name());
            item.put("description", tool.description());
            item.put("inputSchema", tool.inputSchema());
            tools.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tools", tools);
        return result;
    }

    private JsonNode toolsCall(JsonNode id, JsonNode params) {
        String name = params.path("name").asText("");
        McpTool tool = registry.tool(name);
        if (tool == null) {
            return error(id, INVALID_PARAMS, "未知工具：" + name);
        }

        JsonNode argumentsNode = params.get("arguments");
        Map<String, Object> arguments = new LinkedHashMap<>();
        if (argumentsNode != null && !argumentsNode.isNull() && !argumentsNode.isMissingNode()) {
            if (!argumentsNode.isObject()) {
                return error(id, INVALID_PARAMS, "arguments 必须是 JSON 对象");
            }
            arguments = objectMapper.convertValue(argumentsNode,
                    new TypeReference<Map<String, Object>>() { });
        }

        McpToolResult toolResult;
        try {
            toolResult = tool.call(arguments);
        } catch (Exception e) {
            // 工具自身异常不升级为协议错误，转为 isError=true 的工具结果，便于模型自行处理
            toolResult = McpToolResult.error("工具执行异常：" + e.getMessage());
        }

        Map<String, Object> content = new LinkedHashMap<>();
        content.put("type", "text");
        content.put("text", toolResult.text());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", List.of(content));
        result.put("isError", toolResult.isError());
        return success(id, result);
    }

    private Map<String, Object> resourcesList() {
        List<Map<String, Object>> resources = new ArrayList<>();
        for (McpResource resource : registry.resources()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("uri", resource.uri());
            item.put("name", resource.name());
            item.put("description", resource.description());
            item.put("mimeType", resource.mimeType());
            resources.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("resources", resources);
        return result;
    }

    private JsonNode resourcesRead(JsonNode id, JsonNode params) {
        String uri = params.path("uri").asText("");
        McpResource resource = registry.resource(uri);
        if (resource == null) {
            return error(id, RESOURCE_NOT_FOUND, "资源不存在：" + uri);
        }

        String text;
        try {
            text = resource.read();
        } catch (Exception e) {
            return error(id, INTERNAL_ERROR, "读取资源失败：" + e.getMessage());
        }

        Map<String, Object> content = new LinkedHashMap<>();
        content.put("uri", resource.uri());
        content.put("mimeType", resource.mimeType());
        content.put("text", text == null ? "" : text);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("contents", List.of(content));
        return success(id, result);
    }

    // ==================== 响应构造 ====================

    private JsonNode success(JsonNode id, Object result) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("jsonrpc", "2.0");
        node.set("id", id == null || id.isMissingNode() ? NullNode.getInstance() : id);
        node.set("result", objectMapper.valueToTree(result));
        return node;
    }
}
