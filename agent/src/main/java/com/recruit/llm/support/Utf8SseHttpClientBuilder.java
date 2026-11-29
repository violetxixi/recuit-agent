package com.recruit.llm.support;

import dev.langchain4j.exception.HttpException;
import dev.langchain4j.http.client.HttpClient;
import dev.langchain4j.http.client.HttpClientBuilder;
import dev.langchain4j.http.client.HttpClientBuilderLoader;
import dev.langchain4j.http.client.HttpRequest;
import dev.langchain4j.http.client.SuccessfulHttpResponse;
import dev.langchain4j.http.client.sse.ServerSentEvent;
import dev.langchain4j.http.client.sse.ServerSentEventListener;
import dev.langchain4j.http.client.sse.ServerSentEventParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 强制以 UTF-8 解析 SSE 的 HttpClientBuilder。
 * <p>
 * <b>为什么需要这个类</b>：
 * langchain4j 1.0.0 内部 {@code dev.langchain4j.http.client.sse.DefaultServerSentEventParser}
 * 使用 {@code new InputStreamReader(InputStream)}（未指定字符集）读取流式响应，
 * 等价于使用 JVM 默认字符集。在中文 Windows（Java 17 默认 GBK）下，
 * OpenAI 兼容服务返回的 UTF-8 字节会被按 GBK 解码，导致流式回复出现
 * 「璇�鍏�鐧诲綍」这类经典乱码；乱码后的字符串还会被直接落库到 chat_message。
 * （非流式接口用 {@code HttpResponse.BodyHandlers.ofString()}，无 charset 时按 UTF-8 解码，因此正常。）
 * <p>
 * 修复思路：不修改第三方 jar，而是在构建流式模型时注入本包装器：
 * 仅把「流式 execute」入口的 {@link ServerSentEventParser} 替换为 UTF-8 版本，
 * 其余（连接、超时、非流式请求）全部原样委托给默认 JDK 客户端，避免影响其他链路。
 * <p>
 * 注意：本类只用于 {@code OpenAiStreamingChatModel}，同步模型无需使用。
 */
public class Utf8SseHttpClientBuilder implements HttpClientBuilder {

    /** 真实构建器（默认由 ServiceLoader 加载到的 JDK 实现），所有非 SSE 行为都委托给它 */
    private HttpClientBuilder delegate;

    public Utf8SseHttpClientBuilder() {
        this(HttpClientBuilderLoader.loadHttpClientBuilder());
    }

    /** 允许外部传入构建器（便于单测注入替身） */
    Utf8SseHttpClientBuilder(HttpClientBuilder delegate) {
        this.delegate = delegate;
    }

    @Override
    public Duration connectTimeout() {
        return delegate.connectTimeout();
    }

    @Override
    public HttpClientBuilder connectTimeout(Duration connectTimeout) {
        // 用返回值回写：兼容「原地修改并返回 this」与「返回新实例」两种实现
        delegate = delegate.connectTimeout(connectTimeout);
        return this;
    }

    @Override
    public Duration readTimeout() {
        return delegate.readTimeout();
    }

    @Override
    public HttpClientBuilder readTimeout(Duration readTimeout) {
        delegate = delegate.readTimeout(readTimeout);
        return this;
    }

    @Override
    public HttpClient build() {
        HttpClient client = delegate.build();
        return new HttpClient() {

            @Override
            public SuccessfulHttpResponse execute(HttpRequest request) throws HttpException {
                // 非流式请求：响应按 Content-Type 的 charset 解码（缺省 UTF-8），无需干预
                return client.execute(request);
            }

            @Override
            public void execute(HttpRequest request, ServerSentEventListener listener) {
                // OpenAI 流式模型实际走的是这个两参默认方法，内部默认 new DefaultServerSentEventParser()
                client.execute(request, new Utf8ServerSentEventParser(), listener);
            }

            @Override
            public void execute(HttpRequest request, ServerSentEventParser parser,
                                ServerSentEventListener listener) {
                // 无论调用方传入哪种 parser，一律强制替换为 UTF-8 版本
                client.execute(request, new Utf8ServerSentEventParser(), listener);
            }
        };
    }

    /**
     * UTF-8 版 SSE 解析器。
     * <p>
     * 逐行语义与 langchain4j 的 {@code DefaultServerSentEventParser} 保持一致：
     * 空行触发派发、{@code event:}/{@code data:} 累积、EOF 时补派发；
     * 区别仅在于使用 {@link StandardCharsets#UTF_8} 解码。
     */
    private static final class Utf8ServerSentEventParser implements ServerSentEventParser {

        @Override
        public void parse(InputStream inputStream, ServerSentEventListener listener) {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
                String event = null;
                StringBuilder data = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.isEmpty()) {
                        // 空行代表一个 SSE 事件结束：有数据才派发
                        if (!data.isEmpty()) {
                            deliver(listener, new ServerSentEvent(event, data.toString()));
                            event = null;
                            data.setLength(0);
                        }
                    } else if (line.startsWith("event:")) {
                        event = line.substring("event:".length()).trim();
                    } else if (line.startsWith("data:")) {
                        if (!data.isEmpty()) {
                            data.append("\n");
                        }
                        data.append(line.substring("data:".length()).trim());
                    }
                }
                // 流结束时最后一段事件可能没有以空行收尾，需要补派发
                if (!data.isEmpty()) {
                    deliver(listener, new ServerSentEvent(event, data.toString()));
                }
            } catch (IOException e) {
                // 与官方实现一致：读流异常交给监听器（转成模型 onError），不在解析层抛出
                try {
                    listener.onError(e);
                } catch (RuntimeException ignored) {
                    // 监听器自身异常忽略，避免干扰连接释放
                }
            }
        }

        /** 派发事件：监听器内部异常吞掉，保证后续事件仍可继续读取 */
        private static void deliver(ServerSentEventListener listener, ServerSentEvent event) {
            try {
                listener.onEvent(event);
            } catch (RuntimeException ignored) {
                // 与官方 ServerSentEventListenerUtils.ignoringExceptions 行为对齐
            }
        }
    }
}
