package com.recruit.mailclassify.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ResumeRuleEngine 单元测试：覆盖主题 / 正文 / 附件 / 发件人四个维度，以及营销负向特征。
 * 纯本地计算，不依赖数据库与模型。
 */
class ResumeRuleEngineTest {

    private static final double HIGH = 0.85;
    private static final double LOW = 0.15;

    private final ResumeRuleEngine engine = new ResumeRuleEngine();

    @Test
    void resumeAttachmentAndSubject_isDecisiveResume() {
        ResumeRuleEngine.RuleResult result = engine.evaluate(
                "应聘 Java 开发工程师", "李四", "lisi@example.com",
                "李四-个人简历.pdf", "教育经历：某某大学\n工作经历：某某公司",
                HIGH, LOW);

        assertThat(result.decisive()).isTrue();
        assertThat(result.verdict()).isTrue();
        assertThat(result.confidence()).isGreaterThanOrEqualTo(HIGH);
        assertThat(result.matchedRules()).isNotEmpty();
    }

    @Test
    void newsletterMarketing_isDecisiveNonResume() {
        ResumeRuleEngine.RuleResult result = engine.evaluate(
                "双十一限时活动，全场优惠", "某商城", "noreply@shop.example.com",
                null, "点击退订 unsubscribe",
                HIGH, LOW);

        assertThat(result.decisive()).isTrue();
        assertThat(result.verdict()).isFalse();
        assertThat(result.confidence()).isGreaterThanOrEqualTo(HIGH);
    }

    @Test
    void mixedSignals_cannotDecide() {
        // 主题像简历咨询，但无附件、正文没有简历结构 → 分数落在高低阈值之间
        ResumeRuleEngine.RuleResult result = engine.evaluate(
                "简历咨询", "HR", "hr@corp.example.com",
                null, "想了解一下贵公司的岗位情况",
                HIGH, LOW);

        assertThat(result.decisive()).isFalse();
        assertThat(result.verdict()).isNull();
        assertThat(result.score()).isBetween(LOW, HIGH);
    }

    @Test
    void interviewInviteWithoutAttachment_isNonResume() {
        ResumeRuleEngine.RuleResult result = engine.evaluate(
                "面试邀请：请于本周五参加面试", "某公司HR", "hr@corp.example.com",
                null, "请准时参加面试",
                HIGH, LOW);

        assertThat(result.decisive()).isTrue();
        assertThat(result.verdict()).isFalse();
    }

    @Test
    void resumeFileNameInEnglish_isDetected() {
        ResumeRuleEngine.RuleResult result = engine.evaluate(
                "Application for Backend Engineer", "Talent Team", "talent@corp.example.com",
                "ZhangSan_CV.docx, cover-letter.pdf", "Dear Hiring Manager",
                HIGH, LOW);

        assertThat(result.decisive()).isTrue();
        assertThat(result.verdict()).isTrue();
    }
}
