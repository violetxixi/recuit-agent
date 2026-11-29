package com.recruit.personaltool.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.BusinessException;
import com.recruit.personaltool.config.PersonalToolProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * McpJsonRpcClient 集成测试：用 JDK HttpServer 模拟 MCP Streamable HTTP 服务，
 * 覆盖 initialize、notifications/initialized、tools/list、tools/call（SSE 响应）、
 * isError 与 JSON-RPC error 两类异常。
 */
class McpJsonRpcClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private HttpServer server;
    private McpServerConnection connection;
    private McpJsonRpcClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/mcp", this::handle);
        server.start();
        int port = server.getAddress().getPort();

        PersonalToolProperties properties = new PersonalToolProperties();
        properties.setAllowPrivateNetwork(true);
        client = new McpJsonRpcClient(objectMapper, properties,
                new OutboundUrlGuard(properties));
        connection = new McpServerConnection(1L, "http://127.0.0.1:" + port + "/mcp",
                "NONE", null, "");
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        JsonNode node = objectMapper.readTree(body);
        String method = node.path("method").asText();
        int id = node.path("id").asInt();

        if ("initialize".equals(method)) {
            String json = "{\"jsonrpc\":\"2.0\",\"id\":" + id
                    + ",\"result\":{\"protocolVersion\":\"2025-06-18\","
                    + "\"serverInfo\":{\"name\":\"mock-mcp\",\"version\":\"1.0.0\"}}}";
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.getResponseHeaders().add("Mcp-Session-Id", "session-1");
            send(exchange, 200, json);
            return;
        }
        if ("notifications/initialized".equals(method)) {
            exchange.sendResponseHeaders(202, -1);
            exchange.close();
            return;
        }
        if ("tools/list".equals(method)) {
            String json = "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":{\"tools\":["
                    + "{\"name\":\"echo\",\"description\":\"回显\","
                    + "\"inputSchema\":{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\"}},"
                    + "\"required\":[\"text\"]}}]}}";
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            send(exchange, 200, json);
            return;
        }
        if ("tools/call".equals(method)) {
            String toolName = node.path("params").path("name").asText();
            if ("rpc_error".equals(toolName)) {
                String json = "{\"jsonrpc\":\"2.0\",\"id\":" + id
                        + ",\"error\":{\"code\":-32601,\"message\":\"method not found\"}}";
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                send(exchange, 200, json);
                return;
            }
            String result = "boom".equals(toolName)
                    ? "{\"content\":[{\"type\":\"text\",\"text\":\"远端失败\"}],\"isError\":true}"
                    : "{\"content\":[{\"type\":\"text\",\"text\":\"{\\\"echo\\\":\\\"hi\\\"}\"}],\"isError\":false}";
            String data = "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":" + result + "}";
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            send(exchange, 200, "event: message\ndata: " + data + "\n\n");
            return;
        }
        exchange.sendResponseHeaders(404, -1);
        exchange.close();
    }

    private void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @Test
    void initialize_returnsServerInfoAndProtocol() {
        McpServerInfo info = client.initialize(connection);
        assertThat(info.name()).isEqualTo("mock-mcp");
        assertThat(info.version()).isEqualTo("1.0.0");
        assertThat(info.protocolVersion()).isEqualTo("2025-06-18");
    }

    @Test
    void listTools_parsesRemoteDefinitions() {
        List<McpToolDefinition> tools = client.listTools(connection);
        assertThat(tools).hasSize(1);
        assertThat(tools.get(0).name()).isEqualTo("echo");
        assertThat(tools.get(0).inputSchema()).contains("text");
    }

    @Test
    void callTool_sseResponse_returnsParsedJson() {
        Object result = client.callTool(connection, "echo", Map.of("text", "hi"), 5000);
        assertThat(result).isInstanceOf(Map.class);
        assertThat(((Map<?, ?>) result).get("echo")).isEqualTo("hi");
    }

    @Test
    void callTool_isError_throwsBusinessException() {
        assertThatThrownBy(() -> client.callTool(connection, "boom", Map.of(), 5000))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("远端失败");
    }

    @Test
    void callTool_jsonRpcError_throwsBusinessException() {
        assertThatThrownBy(() -> client.callTool(connection, "rpc_error", Map.of(), 5000))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("method not found");
    }
}
