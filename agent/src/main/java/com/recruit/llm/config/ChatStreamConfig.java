package com.recruit.llm.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

/**
 * 流式对话线程资源。
 * <p>
 * 每个 SSE 连接会占用一个工作线程直到生成结束，所以线程池必须有界：
 * 核心/最大 4、队列 32，满后直接拒绝（Controller 转成 error 事件），避免高并发时内存与线程暴涨。
 * 心跳线程单独 1 条，负责给长时间无 token 的连接发送 SSE 注释保活。
 */
@Configuration
public class ChatStreamConfig {

    @Bean(name = "chatStreamExecutor", destroyMethod = "shutdown")
    public ThreadPoolTaskExecutor chatStreamExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(32);
        executor.setThreadNamePrefix("chat-stream-");
        executor.setDaemon(true);
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.setAwaitTerminationSeconds(5);
        executor.initialize();
        return executor;
    }

    @Bean(name = "chatStreamHeartbeat", destroyMethod = "shutdown")
    public ScheduledExecutorService chatStreamHeartbeat() {
        return Executors.newScheduledThreadPool(1, runnable -> {
            Thread thread = new Thread(runnable, "chat-stream-heartbeat");
            thread.setDaemon(true);
            return thread;
        });
    }
}
