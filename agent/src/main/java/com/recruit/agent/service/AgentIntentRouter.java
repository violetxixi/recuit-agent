package com.recruit.agent.service;

import com.recruit.tool.support.AgentToolCatalog.Domain;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 轻量域意图路由。
 * <p>
 * 目标不是做准确率 100% 的意图识别，而是把"明显属于单一业务域"的请求路由到该域，
 * 只下发 4~8 个工具，降低模型选错工具与提示词膨胀的概率。规则非常保守：
 * <ul>
 *   <li>只命中一个域 → 只绑定该域；</li>
 *   <li>命中多个域 → 尝试用"跨域动作词"消歧（如"邮件里的简历导入"归简历域）；</li>
 *   <li>仍无法判定 → 返回空集合，调用方回退到全量工具，保证不因路由而答不上来。</li>
 * </ul>
 * 关键词匹配使用小写文本 + {@code contains}，不引入模型调用，零额外耗时。
 */
@Component
public class AgentIntentRouter {

    /** 分类域关键词：分类、审核、已同步、邮箱概览等 */
    private static final List<String> CLASSIFY_KEYWORDS = List.of(
            "分类", "简历识别", "待审核", "审核", "置信度", "已同步", "本地邮件",
            "邮箱", "分类统计", "标注", "判定依据");

    /** 实时邮件域关键词：收件箱、最新邮件、已读未读、详情等 */
    private static final List<String> MAIL_KEYWORDS = List.of(
            "收件箱", "最新邮件", "未读", "已读", "发件人", "搜索邮件", "邮件详情",
            "看邮件", "收信", "邮件列表", "筛选邮件", "邮件");

    /** 简历域关键词：简历、解析、修正、附件入库等 */
    private static final List<String> RESUME_KEYWORDS = List.of(
            "简历", "解析", "重新解析", "修正", "字段", "附件", "导入", "入库",
            "姓名", "学历", "院校", "专业");

    /** 招聘流程域关键词：岗位、匹配、面试、邀约 */
    private static final List<String> RECRUIT_KEYWORDS = List.of(
            "岗位", "jd", "招聘", "匹配", "面试", "邀约", "候选人", "评分", "职位");

    /** 任务域关键词：异步任务进度查询 */
    private static final List<String> TASK_KEYWORDS = List.of(
            "任务", "进度", "异步", "taskid", "执行状态");

    /**
     * 路由一轮用户输入。
     *
     * @param prompt 用户原始输入（不要传记忆上下文，避免记忆里的旧关键词干扰路由）
     * @return 命中的业务域；空集合表示"无法明确判定，回退全量工具"
     */
    public Set<Domain> route(String prompt) {
        if (prompt == null || prompt.isBlank()) {
            return Set.of();
        }
        String text = prompt.toLowerCase(Locale.ROOT);
        EnumSet<Domain> hits = EnumSet.noneOf(Domain.class);
        if (containsAny(text, CLASSIFY_KEYWORDS)) {
            hits.add(Domain.CLASSIFY);
        }
        if (containsAny(text, MAIL_KEYWORDS)) {
            hits.add(Domain.MAIL);
        }
        if (containsAny(text, RESUME_KEYWORDS)) {
            hits.add(Domain.RESUME);
        }
        if (containsAny(text, RECRUIT_KEYWORDS)) {
            hits.add(Domain.RECRUIT_FLOW);
        }
        if (containsAny(text, TASK_KEYWORDS)) {
            hits.add(Domain.TASK);
        }

        if (hits.isEmpty()) {
            // 寒暄、能力咨询等：回退全量，避免路由误伤
            return Set.of();
        }
        if (hits.size() == 1) {
            return Set.of(hits.iterator().next());
        }

        // ---------- 多域命中消歧 ----------
        // 「邮件里的简历附件导入简历库」：动作目标是简历库，归简历域
        if (hits.contains(Domain.RESUME) && containsAny(text, List.of("导入", "入库", "附件"))) {
            return Set.of(Domain.RESUME);
        }
        // 「简历匹配 / 面试邀约 / 岗位」：动作目标是招聘流程，归招聘流程域
        if (hits.contains(Domain.RECRUIT_FLOW)
                && containsAny(text, List.of("匹配", "面试", "邀约", "岗位", "jd", "职位"))) {
            return Set.of(Domain.RECRUIT_FLOW);
        }
        // 「邮件分类 / 审核 / 已同步」：归分类域
        if (hits.contains(Domain.CLASSIFY)) {
            return Set.of(Domain.CLASSIFY);
        }
        // 任务词只是辅助：若同时命中业务域，去掉 TASK 后只剩一个域则用该域
        if (hits.contains(Domain.TASK)) {
            hits.remove(Domain.TASK);
            if (hits.size() == 1) {
                return Set.of(hits.iterator().next());
            }
        }
        // 真正的跨域请求：回退全量，让模型自行组合（委派开启时也可走子 Agent）
        return Set.of();
    }

    private boolean containsAny(String text, List<String> keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }
}
