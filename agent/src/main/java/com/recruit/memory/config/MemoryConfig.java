package com.recruit.memory.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 记忆模块线程池配置。
 * <p>
 * 记忆捕获（对话结束后写库）必须与对话主流程解耦：
 * <ul>
 *   <li>独立有界线程池，避免与流式对话线程池（chatStreamExecutor）互相抢占；</li>
 *   <li>拒绝策略用 {@link ThreadPoolExecutor.DiscardPolicy}：队列满时直接丢弃本次记忆写入，
 *       绝不能因为"记不下来"而拖慢或阻塞用户对话（需求：不影响原有对话响应速度）。</li>
 * </ul>
 */
@Configuration
public class MemoryConfig {

    /** 异步捕获记忆的线程池（Bean 名 memoryExecutor） */
    @Bean("memoryExecutor")
    public ThreadPoolTaskExecutor memoryExecutor(MemoryProperties properties) {
        int size = Math.max(1, properties.getCaptureThreadPoolSize());
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(size);
        executor.setMaxPoolSize(size);
        executor.setQueueCapacity(Math.max(1, properties.getCaptureQueueCapacity()));
        executor.setThreadNamePrefix("agent-memory-");
        // 队列满 → 丢弃，绝不回退到调用线程执行（否则会阻塞对话请求）
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.DiscardPolicy());
        executor.initialize();
        return executor;
    }
}
