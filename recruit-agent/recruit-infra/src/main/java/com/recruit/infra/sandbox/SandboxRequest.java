package com.recruit.infra.sandbox;

import java.util.List;
import java.util.Map;

/**
 * 沙箱执行请求（P1 FR-AGENT-04 扩展点）。
 * command 为容器内直接执行的参数列表，不经过 shell 拼接。
 */
public record SandboxRequest(String image, List<String> command, Map<String, String> env,
                             Long timeoutMs) {
}
