package com.recruit.infra.sandbox;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 未启用容器沙箱时的兜底实现。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "recruit.sandbox.mode", havingValue = "none", matchIfMissing = true)
public class NoopSandboxExecutor implements SandboxExecutor {

    @Override
    public boolean available() {
        return false;
    }

    @Override
    public SandboxResult execute(SandboxRequest request) {
        return SandboxResult.unavailable("沙箱未启用，请配置 recruit.sandbox.mode=docker");
    }
}
