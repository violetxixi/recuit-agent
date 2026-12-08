package com.recruit.tool.support;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 演示环境待确认操作种子。
 * <p>
 * 待确认操作本身保存在内存中，无法通过 SQL 灌入；仅当配置
 * {@code agent.confirm.demo-seed=true} 时，在应用启动后为 root 用户登记 3 条
 * 可审批/拒绝的演示动作，用于填充「确认中心」测试数据。
 * <p>
 * 默认关闭，不影响正常环境。
 */
@Component
@ConditionalOnProperty(name = "agent.confirm.demo-seed", havingValue = "true")
public class DemoConfirmationSeeder implements ApplicationRunner {

    private final PendingActionRegistry registry;

    public DemoConfirmationSeeder(PendingActionRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed(3L, "send_dingtalk_message", "demo-dingtalk-1",
                "发送钉钉群消息", "招聘协作群 · 品质工程师",
                "发送内容：12月10日 14:00 品质工程师面试提醒，请面试官提前 10 分钟进入会议室。",
                "{\"success\":true,\"message\":\"演示消息已发送\"}");
        seed(4L, "create_interview_calendar", "demo-calendar-1",
                "创建面试日程", "品质工程师 · 赵雅静",
                "2026-12-10 14:00-15:00，面试官：张建国、李娜，地点：A 座 3F 会议室 2。",
                "{\"success\":true,\"eventId\":\"demo-calendar-1001\"}");
        seed(5L, "sync_candidate_to_ats", "demo-ats-1",
                "同步候选人到 ATS", "候选人 赵雅静 → 品质工程师",
                "将候选人简历与投递关系写入外部 ATS 系统。",
                "{\"success\":true,\"atsId\":\"ATS-DEMO-1001\"}");
    }

    private void seed(Long sessionId, String toolCode, String actionKey,
                      String title, String target, String message, String result) {
        registry.createOrGet(1L, sessionId, toolCode, actionKey, title, target, message, () -> result);
    }
}
