package com.recruit.mailclassify.service;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 简历类邮件规则引擎（分类第一道关卡，纯本地计算，毫秒级完成）。
 * <p>
 * 判定维度覆盖需求要求的四项：
 * <ul>
 *   <li>主题：简历 / 求职 / 应聘 / 候选人 / resume / cv 等关键词；</li>
 *   <li>正文：求职意向、教育经历、工作经历、项目经验等简历结构字段；</li>
 *   <li>附件：附件名含"简历/resume/cv"，或附件为 pdf/doc/docx 等简历常见格式；</li>
 *   <li>发件人：HR / 招聘 / 人力资源特征，或来自招聘平台域名。</li>
 * </ul>
 * 同时加入负向特征（营销促销、no-reply 通知、无附件的面试邀约），避免把通知类邮件误判为简历。
 * <p>
 * 输出 resumeScore（0~1，越大越像简历）：
 * <ul>
 *   <li>score ≥ highConfidence → 直接判定"是简历"（规则高置信，不再调用模型）；</li>
 *   <li>score ≤ lowConfidence → 直接判定"非简历"；</li>
 *   <li>介于两者之间 → 无法明确判定，交由 LLM 或人工审核。</li>
 * </ul>
 */
@Component
public class ResumeRuleEngine {

    /** 主题中的简历/求职关键词 */
    private static final String[] SUBJECT_KEYWORDS = {
            "简历", "求职", "应聘", "候选人", "个人履历", "个人简历", "职位申请",
            "resume", "curriculum vitae", "job application", "application for"
    };

    /** 正文中的简历/求职关键词 */
    private static final String[] BODY_KEYWORDS = {
            "简历", "求职意向", "应聘", "候选人", "个人简历", "求职简历",
            "resume", "curriculum vitae"
    };

    /** 正文中的简历结构字段（有多个通常意味着这是一份结构化简历） */
    private static final String[] STRUCTURE_KEYWORDS = {
            "教育经历", "教育背景", "工作经历", "工作经验", "项目经历", "项目经验",
            "实习经历", "技能特长", "专业技能", "自我评价", "毕业院校", "主修课程"
    };

    /** 发件人（显示名或地址）中的 HR / 招聘特征 */
    private static final String[] SENDER_KEYWORDS = {
            "hr", "招聘", "人事", "人力资源", "recruit", "hiring", "talent", "career"
    };

    /** 招聘平台域名特征：来自这些域的邮件大概率是简历投递/转发 */
    private static final String[] JOB_PLATFORM_KEYWORDS = {
            "51job", "zhaopin", "lagou", "liepin", "linkedin", "bosszhipin", "zhipin",
            "maimai", "kanzhun", "shixiseng", "yingjiesheng"
    };

    /** 营销 / 通知类负向关键词 */
    private static final String[] MARKETING_KEYWORDS = {
            "优惠", "促销", "折扣", "退订", "广告", "中奖", "限时活动", "会员日",
            "发票", "账单", "订阅", "unsubscribe", "newsletter", "promotion", "discount", "sale"
    };

    /** no-reply / 系统通知类发件人特征 */
    private static final String[] NO_REPLY_KEYWORDS = {
            "noreply", "no-reply", "donotreply", "do-not-reply", "notification", "notify", "mailer"
    };

    /** 面试邀约特征：无简历附件时，面试通知本身不是简历 */
    private static final String[] INTERVIEW_KEYWORDS = {
            "面试邀请", "面试通知", "面试邀约", "面试安排", "interview invitation", "interview schedule"
    };

    /** 简历常见附件扩展名 */
    private static final String[] RESUME_DOC_EXTENSIONS = {
            ".pdf", ".doc", ".docx", ".rtf", ".wps"
    };

    /** "cv" 需按独立单词匹配，避免命中 service / active 等单词 */
    private static final Pattern CV_PATTERN = Pattern.compile("(?<![a-z])cv(?![a-z])");

    /**
     * 规则判定结果。
     *
     * @param score         简历倾向分数（0~1）
     * @param verdict       非空表示规则可直接定论（true=简历 false=非简历）；null 表示无法明确判定
     * @param confidence    置信度：定论时为该结论的可信度；未定论时为最高倾向的可信度
     * @param matchedRules  命中的规则说明（用于落库追溯）
     */
    public record RuleResult(double score, Boolean verdict, double confidence, List<String> matchedRules) {

        /** 规则是否已能明确判定 */
        public boolean decisive() {
            return verdict != null;
        }
    }

    /**
     * 执行规则判定。
     *
     * @param subject         邮件主题
     * @param fromName        发件人显示名
     * @param fromAddr        发件人地址
     * @param attachmentNames 附件文件名（多个以逗号分隔，可为空）
     * @param body            邮件正文（调用方已按需截断）
     * @param highConfidence  判定为"是简历"的最低分数
     * @param lowConfidence   判定为"非简历"的最高分数
     */
    public RuleResult evaluate(String subject, String fromName, String fromAddr,
                               String attachmentNames, String body,
                               double highConfidence, double lowConfidence) {
        String subj = lower(subject);
        String bodyText = lower(body);
        String sender = lower(fromName) + " " + lower(fromAddr);
        List<String> attachments = splitAttachments(attachmentNames);

        double score = 0.0;
        List<String> hits = new ArrayList<>();

        boolean resumeFileName = false;
        boolean resumeDocExt = false;
        for (String name : attachments) {
            String n = name.toLowerCase(Locale.ROOT);
            if (!resumeFileName && isResumeFileName(n)) {
                resumeFileName = true;
            }
            if (!resumeDocExt && endsWithAny(n, RESUME_DOC_EXTENSIONS)) {
                resumeDocExt = true;
            }
        }
        if (resumeFileName) {
            score += 0.45;
            hits.add("附件名称含简历关键词");
        }
        if (resumeDocExt) {
            score += 0.20;
            hits.add("附件为简历常见格式（pdf/doc/docx）");
        }

        boolean subjectHit = containsAny(subj, SUBJECT_KEYWORDS);
        if (subjectHit) {
            score += 0.35;
            hits.add("主题含简历/求职关键词");
        }

        boolean bodyHit = containsAny(bodyText, BODY_KEYWORDS);
        if (bodyHit) {
            score += 0.30;
            hits.add("正文含简历/求职关键词");
        }

        boolean structureHit = containsAny(bodyText, STRUCTURE_KEYWORDS);
        if (structureHit) {
            score += 0.20;
            hits.add("正文含简历结构字段（教育/工作/项目经历）");
        }

        boolean senderHit = containsAny(sender, SENDER_KEYWORDS)
                || containsAny(lower(fromAddr), JOB_PLATFORM_KEYWORDS);
        if (senderHit) {
            score += 0.15;
            hits.add("发件人具有 HR/招聘平台特征");
        }

        // ---------- 负向特征 ----------
        boolean marketing = containsAny(subj, MARKETING_KEYWORDS)
                || containsAny(bodyText, MARKETING_KEYWORDS);
        if (marketing) {
            score -= 0.45;
            hits.add("命中营销/通知负向特征");
        }

        if (containsAny(lower(fromAddr), NO_REPLY_KEYWORDS)) {
            score -= 0.30;
            hits.add("发件人为 no-reply/系统通知");
        }

        if (containsAny(subj, INTERVIEW_KEYWORDS) && !resumeFileName && !subjectHit) {
            score -= 0.35;
            hits.add("疑似面试邀约而非简历（无简历附件）");
        }

        if (attachments.isEmpty() && !subjectHit && !bodyHit) {
            score -= 0.20;
            hits.add("无附件且无简历关键词");
        }

        double clamped = clamp(score);
        if (clamped >= highConfidence) {
            return new RuleResult(clamped, Boolean.TRUE, clamped, hits);
        }
        if (clamped <= lowConfidence) {
            // 非简历结论的可信度 = 1 - 简历倾向
            return new RuleResult(clamped, Boolean.FALSE, 1.0 - clamped, hits);
        }
        // 无法明确判定：置信度按"更接近哪一侧"取较高者，供日志与人工参考
        double confidence = clamped >= 0.5 ? clamped : 1.0 - clamped;
        return new RuleResult(clamped, null, confidence, hits);
    }

    // ==================== 私有辅助 ====================

    private List<String> splitAttachments(String attachmentNames) {
        List<String> result = new ArrayList<>();
        if (attachmentNames == null || attachmentNames.isBlank()) {
            return result;
        }
        for (String part : attachmentNames.split("[,;，；]")) {
            String name = part.trim();
            if (!name.isEmpty()) {
                result.add(name);
            }
        }
        return result;
    }

    /** 附件名是否含简历语义（简历 / resume / 独立单词 cv） */
    private boolean isResumeFileName(String name) {
        return name.contains("简历") || name.contains("resume")
                || name.contains("curriculum vitae") || CV_PATTERN.matcher(name).find();
    }

    private boolean endsWithAny(String text, String[] suffixes) {
        for (String suffix : suffixes) {
            if (text.endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }

    private boolean containsAny(String text, String[] keywords) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private double clamp(double score) {
        if (score < 0) return 0;
        if (score > 1) return 1;
        return score;
    }

    private String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }
}
