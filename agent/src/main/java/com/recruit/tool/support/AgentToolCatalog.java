package com.recruit.tool.support;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Agent 工具目录（代码侧唯一真源）。
 * <p>
 * 这里集中声明每个 {@code @Tool} 的：所属业务域、风险级别、是否写操作、是否需要确认、默认超时。
 * 作用有三个：
 * <ul>
 *   <li><b>按域绑定</b>：{@code AgentChatService} 依据 {@link com.recruit.agent.service.AgentIntentRouter}
 *       的结果，只绑定相关业务域的工具 Bean，避免 25 个工具一次性下发给模型；</li>
 *   <li><b>治理元数据</b>：评测日志的"是否写操作"、启动时与 {@code agent_tool} 表的一致性校验
 *       都以本目录为准，避免"数据库、注解、硬编码名单"三份真源漂移；</li>
 *   <li><b>可校验</b>：新增工具时先在这里登记，启动校验会检查代码注解、目录、数据库三方是否一致。</li>
 * </ul>
 * 注意：新增 {@code @Tool} 必须同步在本目录登记，并在 Flyway 迁移的 {@code agent_tool} 中播种。
 */
public final class AgentToolCatalog {

    /** 业务域：与 Maven 包边界保持一致，便于按域裁剪工具 */
    public enum Domain {
        /** 实时邮件（IMAP 只读/标记已读） */
        MAIL,
        /** 本地已同步邮件、邮箱概览、简历分类 */
        CLASSIFY,
        /** 简历查询、解析、修正、附件入库、聊天附件读取 */
        RESUME,
        /** 岗位、匹配结果、面试邀约（只读） */
        RECRUIT_FLOW,
        /** 异步任务状态（通用能力，任何域都可用） */
        TASK,
        /** 多 Agent 委派（agent-as-tool） */
        DELEGATION
    }

    /**
     * 单个工具的治理元数据。
     *
     * @param code          工具编码，必须与 {@code @Tool(name)} 完全一致
     * @param domain        所属业务域
     * @param riskLevel     风险级别：L0 只读 / L1 低风险写 / L2 需确认写
     * @param writeOperation 是否写操作
     * @param needConfirm   是否要求用户确认（P2 会由执行器强制校验）
     * @param timeoutSeconds 默认超时（秒）
     */
    public record ToolMeta(String code,
                           Domain domain,
                           String riskLevel,
                           boolean writeOperation,
                           boolean needConfirm,
                           int timeoutSeconds) {
    }

    /** 全部工具元数据：新增 @Tool 时必须同步追加 */
    private static final List<ToolMeta> TOOLS = List.of(
            // ---------- 邮件域 ----------
            new ToolMeta("listMails", Domain.MAIL, "L0", false, false, 10),
            new ToolMeta("searchMails", Domain.MAIL, "L0", false, false, 10),
            new ToolMeta("getMailDetail", Domain.MAIL, "L0", false, false, 10),
            new ToolMeta("markMailRead", Domain.MAIL, "L1", true, true, 15),
            new ToolMeta("markMailUnread", Domain.MAIL, "L1", true, true, 15),
            // ---------- 分类域 ----------
            new ToolMeta("listUserMailboxes", Domain.CLASSIFY, "L0", false, false, 10),
            new ToolMeta("listMailboxMails", Domain.CLASSIFY, "L0", false, false, 10),
            new ToolMeta("classifyMail", Domain.CLASSIFY, "L1", true, true, 30),
            new ToolMeta("listMailClassifications", Domain.CLASSIFY, "L0", false, false, 10),
            new ToolMeta("getMailClassificationDetail", Domain.CLASSIFY, "L0", false, false, 10),
            new ToolMeta("reviewMailClassification", Domain.CLASSIFY, "L2", true, true, 15),
            new ToolMeta("getMailClassifyStats", Domain.CLASSIFY, "L0", false, false, 10),
            // ---------- 简历域 ----------
            new ToolMeta("listResumes", Domain.RESUME, "L0", false, false, 10),
            new ToolMeta("getResumeDetail", Domain.RESUME, "L0", false, false, 10),
            new ToolMeta("reparseResume", Domain.RESUME, "L1", true, true, 120),
            new ToolMeta("updateResumeFields", Domain.RESUME, "L2", true, true, 15),
            new ToolMeta("importResumeFromMail", Domain.RESUME, "L1", true, true, 120),
            new ToolMeta("analyzeResume", Domain.RESUME, "L0", false, false, 10),
            // 聊天附件：上传文本的列表与按需分段读取（只读，无副作用）
            new ToolMeta("listChatAttachments", Domain.RESUME, "L0", false, false, 10),
            new ToolMeta("readChatAttachment", Domain.RESUME, "L0", false, false, 10),
            // ---------- 招聘流程域（查询 + 执行） ----------
            new ToolMeta("listJobs", Domain.RECRUIT_FLOW, "L0", false, false, 10),
            new ToolMeta("listMatchResults", Domain.RECRUIT_FLOW, "L0", false, false, 10),
            new ToolMeta("listInterviewInvitations", Domain.RECRUIT_FLOW, "L0", false, false, 10),
            new ToolMeta("runResumeMatch", Domain.RECRUIT_FLOW, "L1", true, true, 60),
            new ToolMeta("sendInterviewInvitation", Domain.RECRUIT_FLOW, "L2", true, true, 60),
            // ---------- 通用任务 ----------
            new ToolMeta("getTaskStatus", Domain.TASK, "L0", false, false, 10),
            // ---------- 多 Agent 委派 ----------
            new ToolMeta("askMailAgent", Domain.DELEGATION, "L1", false, false, 120),
            new ToolMeta("askClassifyAgent", Domain.DELEGATION, "L1", false, false, 120),
            new ToolMeta("askResumeAgent", Domain.DELEGATION, "L1", false, false, 120),
            new ToolMeta("askRecruitFlowAgent", Domain.DELEGATION, "L1", false, false, 120)
    );

    private static final Map<String, ToolMeta> BY_CODE;
    private static final Map<Domain, Set<String>> BY_DOMAIN;
    private static final Set<String> ALL_CODES;
    private static final Set<String> WRITE_CODES;

    static {
        Map<String, ToolMeta> byCode = new java.util.LinkedHashMap<>();
        Map<Domain, Set<String>> byDomain = new EnumMap<>(Domain.class);
        Set<String> writeCodes = new LinkedHashSet<>();
        for (ToolMeta meta : TOOLS) {
            if (byCode.put(meta.code(), meta) != null) {
                // 目录自身重复属于编码错误，启动即暴露，避免路由/校验拿到不确定结果
                throw new IllegalStateException("AgentToolCatalog 工具编码重复: " + meta.code());
            }
            byDomain.computeIfAbsent(meta.domain(), key -> new LinkedHashSet<>()).add(meta.code());
            if (meta.writeOperation()) {
                writeCodes.add(meta.code());
            }
        }
        BY_CODE = Collections.unmodifiableMap(byCode);
        Map<Domain, Set<String>> domainView = new EnumMap<>(Domain.class);
        byDomain.forEach((domain, codes) -> domainView.put(domain, Collections.unmodifiableSet(codes)));
        BY_DOMAIN = Collections.unmodifiableMap(domainView);
        ALL_CODES = Collections.unmodifiableSet(new LinkedHashSet<>(byCode.keySet()));
        WRITE_CODES = Collections.unmodifiableSet(writeCodes);
    }

    private AgentToolCatalog() {
    }

    /** 全部工具编码（只读） */
    public static Set<String> codes() {
        return ALL_CODES;
    }

    /** 全部写操作工具编码（评测"是否写操作"取此集合） */
    public static Set<String> writeTools() {
        return WRITE_CODES;
    }

    /** 指定业务域下的工具编码 */
    public static Set<String> codesOf(Domain domain) {
        Set<String> codes = BY_DOMAIN.get(domain);
        return codes == null ? Collections.emptySet() : codes;
    }

    /** 按编码取元数据；未登记返回 null */
    public static ToolMeta of(String code) {
        return code == null ? null : BY_CODE.get(code);
    }

    /** 全部元数据（用于启动校验/展示） */
    public static List<ToolMeta> all() {
        return new ArrayList<>(TOOLS);
    }
}
