package com.recruit.infra.sandbox;

/**
 * 工具沙箱执行器。默认 noop，通过 recruit.sandbox.mode=docker 启用容器隔离。
 */
public interface SandboxExecutor {

    boolean available();

    SandboxResult execute(SandboxRequest request);
}
