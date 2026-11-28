package com.recruit.mailsync;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 架构守护测试：独立邮件同步模块（com.recruit.mailsync）只对用户页面开放，
 * AI / Agent 代码不得引用该模块的任何类，确保智能体无法读取同步模块中的用户邮件数据。
 * <p>
 * 规则：{@code src/main/java/com/recruit/agent} 下的所有 .java 文件中
 * 不得出现 {@code com.recruit.mailsync} 或 {@code MailSyncService} 等标识。
 */
class AgentMailIsolationTest {

    /** Agent 相关源码目录（相对模块根目录，surefire 工作目录即模块根） */
    private static final String AGENT_DIR = "src/main/java/com/recruit/agent";

    @Test
    void agentPackageMustNotReferenceMailSyncModule() throws IOException {
        Path agentDir = Paths.get(AGENT_DIR);
        if (!Files.exists(agentDir)) {
            // 目录不存在时无需守护，避免因结构调整导致误报
            return;
        }

        List<String> violations = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(agentDir)) {
            paths.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java"))
                    .forEach(path -> {
                        try {
                            String content = Files.readString(path);
                            if (content.contains("com.recruit.mailsync")
                                    || content.contains("MailSyncService")
                                    || content.contains("MailMessageMapper")) {
                                violations.add(path.toString());
                            }
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    });
        }

        assertThat(violations)
                .as("Agent 包不得引用独立邮件同步模块（权限隔离要求）")
                .isEmpty();
    }
}
