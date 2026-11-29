package com.recruit.agent.service;

import com.recruit.tool.support.AgentToolCatalog.Domain;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AgentIntentRouter 单元测试：单域命中、跨域消歧、无法判定回退。
 * 路由只做关键词判断，不调用模型。
 */
class AgentIntentRouterTest {

    private final AgentIntentRouter router = new AgentIntentRouter();

    @Test
    void realtimeMail_routesToMailDomain() {
        assertThat(router.route("帮我看看最新邮件")).containsExactly(Domain.MAIL);
    }

    @Test
    void classification_review_routesToClassifyDomain() {
        assertThat(router.route("把待审核的邮件分类看一下")).containsExactly(Domain.CLASSIFY);
    }

    @Test
    void mailResumeImport_routesToResumeDomain() {
        assertThat(router.route("把最新邮件里的简历附件导入简历库")).containsExactly(Domain.RESUME);
    }

    @Test
    void resumeMatch_routesToRecruitFlowDomain() {
        assertThat(router.route("查一下王靖东的简历匹配结果")).containsExactly(Domain.RECRUIT_FLOW);
    }

    @Test
    void taskProgress_routesToTaskDomain() {
        assertThat(router.route("任务 12 的进度")).containsExactly(Domain.TASK);
    }

    @Test
    void mailboxOverview_routesToClassifyDomain() {
        assertThat(router.route("我有哪些邮箱")).containsExactly(Domain.CLASSIFY);
    }

    @Test
    void greeting_fallsBackToAllTools() {
        assertThat(router.route("你好")).isEmpty();
    }
}
