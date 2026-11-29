package com.recruit.llm.support;

import dev.langchain4j.http.client.HttpClient;
import dev.langchain4j.http.client.HttpClientBuilder;
import dev.langchain4j.http.client.HttpRequest;
import dev.langchain4j.http.client.SuccessfulHttpResponse;
import dev.langchain4j.http.client.sse.ServerSentEvent;
import dev.langchain4j.http.client.sse.ServerSentEventListener;
import dev.langchain4j.http.client.sse.ServerSentEventParser;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link Utf8SseHttpClientBuilder} 单元测试（不发起真实网络请求）。
 * <p>
 * D1 回归：langchain4j 1.0.0 默认 SSE 解析器使用 JVM 默认字符集（中文 Windows 为 GBK），
 * 会把 UTF-8 的流式回复解码成乱码。这里验证包装器确实替换了解析器，且中文可正确解析。
 */
class Utf8SseHttpClientBuilderTest {

    @Test
    void streamingExecute_replacesParserAndDecodesChineseAsUtf8() {
        // 捕获包装器传给底层客户端的解析器
        AtomicReference<ServerSentEventParser> capturedParser = new AtomicReference<>();
        HttpClient fakeClient = new HttpClient() {
            @Override
            public SuccessfulHttpResponse execute(HttpRequest request) {
                throw new UnsupportedOperationException("本用例只验证流式路径");
            }

            @Override
            public void execute(HttpRequest request, ServerSentEventParser parser,
                                ServerSentEventListener listener) {
                capturedParser.set(parser);
            }
        };

        HttpClientBuilder fakeBuilder = new HttpClientBuilder() {
            private Duration connectTimeout;
            private Duration readTimeout;

            @Override
            public Duration connectTimeout() {
                return connectTimeout;
            }

            @Override
            public HttpClientBuilder connectTimeout(Duration connectTimeout) {
                this.connectTimeout = connectTimeout;
                return this;
            }

            @Override
            public Duration readTimeout() {
                return readTimeout;
            }

            @Override
            public HttpClientBuilder readTimeout(Duration readTimeout) {
                this.readTimeout = readTimeout;
                return this;
            }

            @Override
            public HttpClient build() {
                return fakeClient;
            }
        };

        HttpClient client = new Utf8SseHttpClientBuilder(fakeBuilder).build();
        List<ServerSentEvent> events = new ArrayList<>();
        ServerSentEventListener listener = new ServerSentEventListener() {
            @Override
            public void onEvent(ServerSentEvent event) {
                events.add(event);
            }

            @Override
            public void onError(Throwable error) {
                throw new AssertionError("解析不应报错", error);
            }
        };

        // 调两参默认方法：包装器应替换为 UTF-8 解析器
        client.execute(null, listener);
        assertThat(capturedParser.get()).isNotNull();

        String body = "data: {\"text\":\"请先登录您的邮箱\"}\n\n";
        capturedParser.get().parse(
                new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)), listener);

        assertThat(events).hasSize(1);
        assertThat(events.get(0).data()).isEqualTo("{\"text\":\"请先登录您的邮箱\"}");
    }
}
