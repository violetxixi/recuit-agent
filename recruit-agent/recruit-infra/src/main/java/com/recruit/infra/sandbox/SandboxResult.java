package com.recruit.infra.sandbox;

/**
 * 沙箱执行结果。
 */
public record SandboxResult(boolean success, int exitCode, String stdout, String stderr,
                            long elapsedMs, boolean truncated) {

    public static SandboxResult unavailable(String message) {
        return new SandboxResult(false, -1, "", message, 0, false);
    }
}
