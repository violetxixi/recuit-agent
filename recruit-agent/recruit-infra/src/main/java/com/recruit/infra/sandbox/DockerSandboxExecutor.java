package com.recruit.infra.sandbox;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Docker 容器沙箱：禁用网络、只读根文件系统、限制 CPU/内存/进程数，超时强制终止。
 * 仅暴露给受控工具执行器使用，不提供任意命令的对外入口。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "recruit.sandbox.mode", havingValue = "docker")
public class DockerSandboxExecutor implements SandboxExecutor {

    private static final int MAX_OUTPUT_BYTES = 64 * 1024;

    @Value("${recruit.sandbox.docker-bin:docker}")
    private String dockerBin;

    @Value("${recruit.sandbox.image:eclipse-temurin:17-jre-alpine}")
    private String defaultImage;

    @Value("${recruit.sandbox.timeout-ms:15000}")
    private long timeoutMs;

    @Value("${recruit.sandbox.memory-mb:256}")
    private int memoryMb;

    @Value("${recruit.sandbox.cpus:0.5}")
    private String cpus;

    @Value("${recruit.sandbox.network-enabled:false}")
    private boolean networkEnabled;

    @Override
    public boolean available() {
        return StringUtils.hasText(defaultImage);
    }

    @Override
    public SandboxResult execute(SandboxRequest request) {
        if (!available()) {
            return SandboxResult.unavailable("沙箱镜像未配置");
        }
        if (request == null || request.command() == null || request.command().isEmpty()) {
            return SandboxResult.unavailable("沙箱命令不能为空");
        }
        Path workDir = null;
        long start = System.currentTimeMillis();
        try {
            workDir = Files.createTempDirectory("recruit-sandbox-");
            List<String> command = buildCommand(request, workDir);
            Process process = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .start();
            CompletableFuture<String> output = CompletableFuture.supplyAsync(
                    () -> readOutput(process.getInputStream()));
            long timeout = request.timeoutMs() == null ? timeoutMs : request.timeoutMs();
            boolean finished = process.waitFor(timeout, TimeUnit.MILLISECONDS);
            long elapsed = System.currentTimeMillis() - start;
            if (!finished) {
                process.destroyForcibly();
                return new SandboxResult(false, -1, "", "沙箱执行超时（" + timeout + "ms）",
                        elapsed, false);
            }
            String text = output.get(2, TimeUnit.SECONDS);
            boolean truncated = text.getBytes(StandardCharsets.UTF_8).length > MAX_OUTPUT_BYTES;
            return new SandboxResult(process.exitValue() == 0, process.exitValue(),
                    truncate(text), "", elapsed, truncated);
        } catch (Exception e) {
            log.warn("沙箱执行失败: {}", e.getMessage());
            return new SandboxResult(false, -1, "",
                    "沙箱执行失败: " + e.getMessage(), System.currentTimeMillis() - start, false);
        } finally {
            deleteQuietly(workDir);
        }
    }

    private List<String> buildCommand(SandboxRequest request, Path workDir) {
        List<String> command = new ArrayList<>();
        command.add(dockerBin);
        command.add("run");
        command.add("--rm");
        command.add("--network=" + (networkEnabled ? "bridge" : "none"));
        command.add("--memory=" + memoryMb + "m");
        command.add("--cpus=" + cpus);
        command.add("--pids-limit=64");
        command.add("--read-only");
        command.add("--security-opt=no-new-privileges");
        command.add("--cap-drop=ALL");
        command.add("-v");
        command.add(workDir.toAbsolutePath() + ":/workspace");
        command.add("-w");
        command.add("/workspace");
        if (request.env() != null) {
            for (Map.Entry<String, String> entry : request.env().entrySet()) {
                command.add("-e");
                command.add(entry.getKey() + "=" + entry.getValue());
            }
        }
        command.add(StringUtils.hasText(request.image()) ? request.image() : defaultImage);
        command.addAll(request.command());
        return command;
    }

    private String readOutput(InputStream input) {
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            int total = 0;
            while ((read = in.read(buffer)) != -1) {
                if (total < MAX_OUTPUT_BYTES) {
                    int length = Math.min(read, MAX_OUTPUT_BYTES - total);
                    out.write(buffer, 0, length);
                    total += length;
                }
            }
            return out.toString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        return bytes.length <= MAX_OUTPUT_BYTES ? text
                : new String(bytes, 0, MAX_OUTPUT_BYTES, StandardCharsets.UTF_8);
    }

    private void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try (var stream = Files.walk(path)) {
            stream.sorted(Comparator.reverseOrder()).forEach(item -> {
                try {
                    Files.deleteIfExists(item);
                } catch (IOException ignored) {
                    // 容器可能生成 root 权限文件，忽略清理失败
                }
            });
        } catch (IOException ignored) {
            // 忽略
        }
    }
}
