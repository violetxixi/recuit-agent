package com.recruit.app.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 关键链路指标（Micrometer，随 actuator 暴露）。
 */
@Component
@RequiredArgsConstructor
public class RecruitMetrics {

    private final MeterRegistry registry;

    public void mailFetched(int count) {
        if (count <= 0) {
            return;
        }
        Counter.builder("recruit.mail.fetched")
                .description("同步新增邮件数")
                .register(registry)
                .increment(count);
    }

    public void inviteSent(boolean success) {
        Counter.builder("recruit.invitation.send")
                .tag("result", success ? "success" : "fail")
                .register(registry)
                .increment();
    }

    public void toolInvoked(String riskLevel) {
        Counter.builder("recruit.tool.invoke")
                .tag("risk", riskLevel == null ? "UNKNOWN" : riskLevel)
                .register(registry)
                .increment();
    }

    public void approvalHandled(String action) {
        Counter.builder("recruit.approval.handle")
                .tag("action", action == null ? "UNKNOWN" : action)
                .register(registry)
                .increment();
    }

    public void retentionPurged(int mails, int resumes) {
        if (mails > 0) {
            Counter.builder("recruit.retention.purged").tag("type", "mail")
                    .register(registry).increment(mails);
        }
        if (resumes > 0) {
            Counter.builder("recruit.retention.purged").tag("type", "resume")
                    .register(registry).increment(resumes);
        }
    }
}
