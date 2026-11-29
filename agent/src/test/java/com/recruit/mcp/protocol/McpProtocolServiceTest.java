package com.recruit.mcp.protocol;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.mcp.config.McpServerProperties;
import com.recruit.mcp.model.McpResource;
import com.recruit.mcp.model.McpTool;
import com.recruit.mcp.registry.McpRegistry;
import com.recruit.mcp.resources.GettingStartedResource;
import com.recruit.mcp.resources.ServerInfoResource;
import com.recruit.mcp.tools.CurrentTimeTool;
import com.recruit.mcp.tools.EchoTool;
import com.recruit.mcp.tools.SystemInfoTool;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * MCP 协议层单元测试：验证 initialize 协商、能力发现、工具/资源调用与错误码。
 * 不启动 Spring、不占端口，直接驱动 {@link McpProtocolService}。
 */
class McpProtocolServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private McpProtocolService service;

    @BeforeEach
    void setUp() {
        McpServerProperties properties = new McpServerProperties();
        properties.setName("recruit-agent-mcp");
        properties.setVersion("1.0.0");

        List<McpTool> tools = List.of(
                new SystemInfoTool(properties, objectMapper),
                new EchoTool(),
                new CurrentTimeTool());
        List<McpResource> resources = List.of(
                new ServerInfoResource(properties, objectMapper),
                new GettingStartedResource(properties));
        service = new McpProtocolService(new McpRegistry(tools, resources), properties, objectMapper);
    }

    @Test
    void initialize_returnsCapabilitiesAndServerInfo() throws Exception {
        JsonNode response = service.dispatch(request("""
                {"jsonrpc":"2.0","id":1,"method":"initialize",
                 "params":{"protocolVersion":"2025-06-18","capabilities":{},
                           "clientInfo":{"name":"test-client","version":"1.0"}}}
                """));

        assertThat(response.path("jsonrpc").asText()).isEqualTo("2.0");
        assertThat(response.path("id").asInt()).isEqualTo(1);
        assertThat(response.path("result").path("protocolVersion").asText()).isEqualTo("2025-06-18");
        assertThat(response.path("result").path("capabilities").has("tools")).isTrue();
        assertThat(response.path("result").path("capabilities").has("resources")).isTrue();
        assertThat(response.path("result").path("serverInfo").path("name").asText())
                .isEqualTo("recruit-agent-mcp");
    }

    @Test
    void initialize_unknownProtocolVersion_fallsBackToServerVersion() throws Exception {
        JsonNode response = service.dispatch(request("""
                {"jsonrpc":"2.0","id":2,"method":"initialize",
                 "params":{"protocolVersion":"1999-01-01"}}
                """));

        assertThat(response.path("result").path("protocolVersion").asText()).isEqualTo("2025-06-18");
    }

    @Test
    void toolsList_containsRegisteredTools() throws Exception {
        JsonNode response = service.dispatch(request(
                "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/list\"}"));

        JsonNode tools = response.path("result").path("tools");
        assertThat(tools.isArray()).isTrue();
        assertThat(tools.size()).isEqualTo(3);
        assertThat(tools.findValuesAsText("name")).contains("system_info", "echo", "current_time");
        // 每个工具都必须带 JSON Schema
        tools.forEach(tool -> assertThat(tool.path("inputSchema").path("type").asText()).isEqualTo("object"));
    }

    @Test
    void toolsCall_echo_returnsTextContent() throws Exception {
        JsonNode response = service.dispatch(request("""
                {"jsonrpc":"2.0","id":4,"method":"tools/call",
                 "params":{"name":"echo","arguments":{"message":"hello mcp"}}}
                """));

        assertThat(response.path("result").path("isError").asBoolean()).isFalse();
        assertThat(response.path("result").path("content").get(0).path("type").asText()).isEqualTo("text");
        assertThat(response.path("result").path("content").get(0).path("text").asText())
                .isEqualTo("hello mcp");
    }

    @Test
    void toolsCall_invalidTimezone_returnsToolError() throws Exception {
        JsonNode response = service.dispatch(request("""
                {"jsonrpc":"2.0","id":5,"method":"tools/call",
                 "params":{"name":"current_time","arguments":{"timezone":"Mars/Olympus"}}}
                """));

        assertThat(response.path("result").path("isError").asBoolean()).isTrue();
        assertThat(response.path("result").path("content").get(0).path("text").asText())
                .contains("非法时区");
    }

    @Test
    void toolsCall_unknownTool_returnsInvalidParams() throws Exception {
        JsonNode response = service.dispatch(request("""
                {"jsonrpc":"2.0","id":6,"method":"tools/call",
                 "params":{"name":"not_exists","arguments":{}}}
                """));

        assertThat(response.path("error").path("code").asInt()).isEqualTo(-32602);
    }

    @Test
    void resourcesList_and_read_work() throws Exception {
        JsonNode list = service.dispatch(request(
                "{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"resources/list\"}"));
        assertThat(list.path("result").path("resources").size()).isEqualTo(2);

        JsonNode read = service.dispatch(request("""
                {"jsonrpc":"2.0","id":8,"method":"resources/read",
                 "params":{"uri":"mcp://server/info"}}
                """));
        String text = read.path("result").path("contents").get(0).path("text").asText();
        assertThat(text).contains("recruit-agent-mcp");
        assertThat(read.path("result").path("contents").get(0).path("mimeType").asText())
                .isEqualTo("application/json");
    }

    @Test
    void resourcesRead_unknownUri_returnsResourceNotFound() throws Exception {
        JsonNode response = service.dispatch(request("""
                {"jsonrpc":"2.0","id":9,"method":"resources/read",
                 "params":{"uri":"mcp://server/unknown"}}
                """));

        assertThat(response.path("error").path("code").asInt()).isEqualTo(-32002);
    }

    @Test
    void unknownMethod_returnsMethodNotFound() throws Exception {
        JsonNode response = service.dispatch(request(
                "{\"jsonrpc\":\"2.0\",\"id\":10,\"method\":\"unknown/method\"}"));

        assertThat(response.path("error").path("code").asInt()).isEqualTo(-32601);
    }

    @Test
    void ping_returnsEmptyResult() throws Exception {
        JsonNode response = service.dispatch(request(
                "{\"jsonrpc\":\"2.0\",\"id\":11,\"method\":\"ping\"}"));

        assertThat(response.path("result").isObject()).isTrue();
        assertThat(response.path("error").isMissingNode()).isTrue();
    }

    @Test
    void invalidJsonRpcVersion_returnsInvalidRequest() throws Exception {
        JsonNode response = service.dispatch(request(
                "{\"id\":12,\"method\":\"ping\"}"));

        assertThat(response.path("error").path("code").asInt()).isEqualTo(-32600);
    }

    @Test
    void duplicateToolName_isRejectedAtStartup() {
        assertThatThrownBy(() -> new McpRegistry(List.of(new EchoTool(), new EchoTool()), List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MCP 工具名称重复");
    }

    private JsonNode request(String json) throws Exception {
        return objectMapper.readTree(json);
    }
}
