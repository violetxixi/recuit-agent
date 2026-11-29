package com.recruit.personaltool.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.BusinessException;
import com.recruit.personaltool.config.PersonalToolProperties;
import com.recruit.personaltool.entity.PersonalTool;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HttpApiToolHandler 集成测试：用 JDK 内置 HttpServer 起真实 HTTP 服务，
 * 覆盖 GET + Query + Bearer、POST + Body + API Key、非 2xx、内网地址拦截。
 */
class HttpApiToolHandlerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private HttpServer server;
    private int port;
    private PersonalToolProperties properties;
    private HttpApiToolHandler handler;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
        port = server.getAddress().getPort();
        properties = new PersonalToolProperties();
        properties.setAllowPrivateNetwork(true);
        handler = new HttpApiToolHandler(objectMapper, new TemplateRenderer(objectMapper),
                new OutboundUrlGuard(properties), properties);
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if ("/error".equals(path)) {
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
            return;
        }
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String auth = exchange.getRequestHeaders().getFirst("Authorization");
        String apiKey = exchange.getRequestHeaders().getFirst("X-Key");
        String trace = exchange.getRequestHeaders().getFirst("X-Test");
        String query = exchange.getRequestURI().getRawQuery();
        String json = "{\"code\":0,\"data\":{"
                + "\"auth\":\"" + nullSafe(auth) + "\","
                + "\"apiKey\":\"" + nullSafe(apiKey) + "\","
                + "\"trace\":\"" + nullSafe(trace) + "\","
                + "\"query\":\"" + nullSafe(query) + "\","
                + "\"body\":" + (body.isBlank() ? "null" : body)
                + "}}";
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private String nullSafe(String value) {
        return value == null ? "" : value.replace("\"", "\\\"");
    }

    @Test
    void execute_getWithQueryAndBearer_returnsExtractedData() {
        PersonalTool tool = tool("""
                {"method":"GET","url":"http://127.0.0.1:%d/api/search",
                 "query":{"q":"{{args.q}}"},"authType":"BEARER","responsePath":"$.data"}
                """.formatted(port));
        Object result = handler.execute(execution(tool, Map.of("q", "hello"), "token-1"));
        assertThat(result).isInstanceOf(Map.class);
        Map<?, ?> data = (Map<?, ?>) result;
        assertThat(data.get("auth")).isEqualTo("Bearer token-1");
        assertThat(String.valueOf(data.get("query"))).contains("q=hello");
    }

    @Test
    void execute_postWithBodyHeadersAndApiKey_sendsRenderedPayload() {
        PersonalTool tool = tool("""
                {"method":"POST","url":"http://127.0.0.1:%d/api/search",
                 "headers":{"X-Test":"{{args.name}}","Content-Type":"application/json"},
                 "bodyTemplate":"{\\"name\\":\\"{{args.name}}\\"}",
                 "authType":"API_KEY","authHeader":"X-Key"}
                """.formatted(port));
        Object result = handler.execute(execution(tool, Map.of("name", "张三"), "key-1"));
        Map<?, ?> data = (Map<?, ?>) ((Map<?, ?>) result).get("data");
        assertThat(data.get("apiKey")).isEqualTo("key-1");
        assertThat(data.get("trace")).isEqualTo("张三");
        assertThat(data.get("body")).isEqualTo(Map.of("name", "张三"));
    }

    @Test
    void execute_textResponseMode_returnsRawText() {
        PersonalTool tool = tool("""
                {"method":"GET","url":"http://127.0.0.1:%d/api/search","responseMode":"TEXT"}
                """.formatted(port));
        Object result = handler.execute(execution(tool, Map.of(), ""));
        assertThat(result).isInstanceOf(String.class);
        assertThat(String.valueOf(result)).contains("\"code\":0");
    }

    @Test
    void execute_non2xx_throwsReadableError() {
        PersonalTool tool = tool("""
                {"method":"GET","url":"http://127.0.0.1:%d/error"}
                """.formatted(port));
        assertThatThrownBy(() -> handler.execute(execution(tool, Map.of(), "")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("HTTP 500");
    }

    @Test
    void execute_privateNetworkBlocked_whenNotAllowed() {
        PersonalToolProperties strict = new PersonalToolProperties();
        strict.setAllowPrivateNetwork(false);
        HttpApiToolHandler strictHandler = new HttpApiToolHandler(objectMapper,
                new TemplateRenderer(objectMapper), new OutboundUrlGuard(strict), strict);
        PersonalTool tool = tool("""
                {"method":"GET","url":"http://127.0.0.1:%d/api/search"}
                """.formatted(port));
        assertThatThrownBy(() -> strictHandler.execute(execution(tool, Map.of(), "")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("禁止访问内网");
    }

    @Test
    void execute_missingUrl_throws() {
        PersonalTool tool = tool("{\"method\":\"GET\"}");
        assertThatThrownBy(() -> handler.execute(execution(tool, Map.of(), "")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("接口地址");
    }

    private PersonalTool tool(String config) {
        PersonalTool tool = new PersonalTool();
        tool.setId(1L);
        tool.setUserId(7L);
        tool.setToolCode("http_demo");
        tool.setToolName("HTTP 测试");
        tool.setToolType("HTTP");
        tool.setConfigJson(config);
        tool.setTimeoutMs(5000);
        return tool;
    }

    private PersonalToolExecution execution(PersonalTool tool, Map<String, Object> args, String secret) {
        return new PersonalToolExecution(7L, tool, args, secret, null);
    }
}
