package com.recruit.agent.service;

import dev.langchain4j.model.ModelProvider;
import dev.langchain4j.model.chat.Capability;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.listener.ChatModelListener;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ChatRequestParameters;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;

/**
 * 会"带上登录身份"的流式模型包装器。
 * <p>
 * <b>为什么需要它：</b>流式对话时，LangChain4j 的工具调用（{@code @Tool} 方法）不是在我们发起
 * {@code chat()} 的业务线程里执行，而是在底层 HTTP 客户端（OkHttp / JDK HttpClient）的回调线程里执行。
 * 而 {@code SecurityContextHolder} 默认是 ThreadLocal，回调线程上没有登录上下文，于是工具内部的
 * {@code CurrentUserHolder.getUserId()} 取到 null，表现为"已绑定邮箱却提示未登录"这类故障
 * （{@code tool_call_log.user_id = NULL}、工具返回 401）。
 * <p>
 * <b>做法：</b>把上游传入的 {@link StreamingChatResponseHandler} 再包一层，在每个回调进入业务代码
 * （包括 AiServices 内部"执行工具 → 再次请求模型"的循环）之前，把发起对话时的 SecurityContext
 * 还原到当前回调线程，执行完再恢复成原值，避免污染模型客户端复用的线程池。
 * <p>
 * 只包装 {@code doChat}：{@link StreamingChatModel#chat(ChatRequest, StreamingChatResponseHandler)}
 * 的默认实现就是转调 {@code doChat}，重写一个入口即可保证所有调用路径都经过包装，不会重复包装。
 * <p>
 * 需要按"用户"维度创建实例（Cache 键包含 userId），不要跨用户复用，否则会把 A 用户的身份带给 B 用户。
 */
public final class ContextualStreamingChatModel implements StreamingChatModel {

    private static final Logger log = LoggerFactory.getLogger(ContextualStreamingChatModel.class);

    /** 真正做请求的模型（OpenAI 兼容客户端等） */
    private final StreamingChatModel delegate;
    /** 发起对话那一刻的登录身份快照（只取 Authentication，避免持有整个请求上下文） */
    private final SecurityContext identity;

    private ContextualStreamingChatModel(StreamingChatModel delegate, SecurityContext identity) {
        this.delegate = delegate;
        this.identity = identity;
    }

    /**
     * 包装模型：把当前线程的 SecurityContext 快照带进模型回调线程。
     *
     * @param delegate 原始流式模型
     * @return 包装后的模型；原始模型为 null 时直接返回 null（调用方无需额外判空）
     */
    public static StreamingChatModel wrap(StreamingChatModel delegate) {
        if (delegate == null) {
            return null;
        }
        return new ContextualStreamingChatModel(delegate, snapshot());
    }

    /** 复制当前线程的认证信息；未登录时返回空上下文，回调线程中工具会得到明确的"未登录"错误 */
    private static SecurityContext snapshot() {
        SecurityContext snapshot = SecurityContextHolder.createEmptyContext();
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            log.warn("流式对话缺少登录上下文：工具调用将以未登录身份执行，用户维度的工具会返回 401");
        } else {
            snapshot.setAuthentication(authentication);
        }
        return snapshot;
    }

    @Override
    public void doChat(ChatRequest request, StreamingChatResponseHandler handler) {
        // 关键：把 handler 的所有回调都放进"带身份"的上下文里执行
        delegate.chat(request, new StreamingChatResponseHandler() {
            @Override
            public void onPartialResponse(String text) {
                withIdentity(() -> handler.onPartialResponse(text));
            }

            @Override
            public void onCompleteResponse(ChatResponse response) {
                // 工具执行发生在这个回调内部（AiServices 会同步执行工具并再次请求模型），因此必须包住
                withIdentity(() -> handler.onCompleteResponse(response));
            }

            @Override
            public void onError(Throwable error) {
                withIdentity(() -> handler.onError(error));
            }
        });
    }

    /**
     * 在回调线程上临时还原登录身份，执行结束后恢复原值。
     * <p>
     * 回调线程是模型客户端复用的（OkHttp Dispatcher 线程），必须恢复而不是清空，
     * 否则会把别的请求残留的身份串给下一个使用同一线程的调用。
     */
    private void withIdentity(Runnable action) {
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContextHolder.setContext(identity);
        try {
            action.run();
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    // ---------- 以下默认方法原样委托，保证 AiServices 读取到的模型能力与原始模型完全一致 ----------

    @Override
    public ChatRequestParameters defaultRequestParameters() {
        return delegate.defaultRequestParameters();
    }

    @Override
    public List<ChatModelListener> listeners() {
        return delegate.listeners();
    }

    @Override
    public ModelProvider provider() {
        return delegate.provider();
    }

    @Override
    public Set<Capability> supportedCapabilities() {
        return delegate.supportedCapabilities();
    }
}
