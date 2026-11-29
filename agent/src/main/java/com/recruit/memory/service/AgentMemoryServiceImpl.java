package com.recruit.memory.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.PageResult;
import com.recruit.memory.dto.MemorySettingsVO;
import com.recruit.memory.dto.MemoryUpdateRequest;
import com.recruit.memory.entity.AgentMemory;
import com.recruit.memory.mapper.AgentMemoryMapper;
import com.recruit.memory.support.MemoryExtractor;
import com.recruit.memory.support.MemoryTypes;
import com.recruit.memory.support.ShortTermMemoryCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Agent 分层记忆服务实现。
 * <p>
 * 三层记忆的写入与检索策略：
 * <ul>
 *   <li><b>短期</b>：每轮对话写一条"用户 + 助手"摘要，按会话保留最近
 *       {@link MemoryProperties#getShortTermRounds()} 轮，超出立即删除最旧的；</li>
 *   <li><b>长期偏好</b>：规则提取"以后/默认/优先/请记住…"类句子，非永久记录设置
 *       {@code expire_time = 最近访问 + 90 天}；</li>
 *   <li><b>关键信息</b>：邮箱/手机号/姓名/岗位/公司等实体事实，跨会话检索。</li>
 * </ul>
 * 性能与稳定性约束：
 * <ul>
 *   <li>生成前的检索是同步的（3 条带索引的查询，成本毫秒级），只读取少量记录；</li>
 *   <li>访问时间刷新、对话捕获全部丢进独立线程池，写库失败只记日志，不影响对话返回；</li>
 *   <li>任何记忆相关异常都降级处理：检索失败 → 不注入；捕获失败 → 丢弃本次记忆。</li>
 * </ul>
 */
@Service
public class AgentMemoryServiceImpl implements AgentMemoryService {

    private static final Logger log = LoggerFactory.getLogger(AgentMemoryServiceImpl.class);

    /** 管理接口单页上限 */
    private static final int MAX_PAGE_SIZE = 100;
    /** 记忆内容最大长度（与 agent_memory.content VARCHAR(1000) 对齐） */
    private static final int MAX_CONTENT_CHARS = 1000;
    /** 短期记忆里用户输入的最大保留字符数 */
    private static final int SHORT_TERM_INPUT_CHARS = 400;
    /** 短期记忆里助手回复的最大保留字符数 */
    private static final int SHORT_TERM_REPLY_CHARS = 600;
    /** 注入上下文时单条记忆的最大展示字符数 */
    private static final int CONTEXT_ITEM_CHARS = 160;
    /** 检索关键词最多取几个 */
    private static final int MAX_QUERY_TOKENS = 6;

    /** 查询关键词提取：邮箱 / 手机号 / 连续字母数字 */
    private static final Pattern TOKEN_PATTERN = Pattern.compile(
            "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+|(?<!\\d)1[3-9]\\d{9}(?!\\d)|[A-Za-z0-9]{2,20}");

    private final AgentMemoryMapper mapper;
    /** 全局配置（DB 单行配置，运行时可改；读不到回退 yml） */
    private final MemorySettingsService settings;
    private final MemoryExtractor extractor;
    /** 短期记忆内存缓存：下一轮对话的即时上下文优先读这里 */
    private final ShortTermMemoryCache shortTermCache;
    /** 记忆异步执行器：捕获与访问时间刷新都在这里执行，绝不占用对话线程 */
    private final TaskExecutor memoryExecutor;

    public AgentMemoryServiceImpl(AgentMemoryMapper mapper,
                                  MemorySettingsService settings,
                                  MemoryExtractor extractor,
                                  ShortTermMemoryCache shortTermCache,
                                  @Qualifier("memoryExecutor") TaskExecutor memoryExecutor) {
        this.mapper = mapper;
        this.settings = settings;
        this.extractor = extractor;
        this.shortTermCache = shortTermCache;
        this.memoryExecutor = memoryExecutor;
    }

    /** 当前生效配置；内部 60 秒内存快照，可放心在每个方法里调用 */
    private MemorySettingsVO config() {
        return settings.current();
    }

    // ==================== 对话链路：检索注入 ====================

    @Override
    public String buildContext(Long userId, Long sessionId, String query) {
        if (!config().isEnabled() || userId == null) {
            return "";
        }
        try {
            MemorySettingsVO cfg = config();
            List<AgentMemory> working = loadWorking(userId, sessionId);
            List<AgentMemory> shortTerm = loadShortTerm(userId, sessionId, cfg);
            List<AgentMemory> longTerm = loadRelevant(userId, MemoryTypes.LONG_TERM,
                    query, cfg.getContextLongTermLimit(), true);
            List<AgentMemory> facts = loadRelevant(userId, MemoryTypes.KEY_FACT,
                    query, cfg.getContextKeyFactLimit(), true);
            if (working.isEmpty() && shortTerm.isEmpty() && longTerm.isEmpty() && facts.isEmpty()) {
                return "";
            }
            // 被注入即视为"访问"：异步刷新访问次数与过期时间，不阻塞本次生成
            List<AgentMemory> touched = new ArrayList<>(working);
            touched.addAll(shortTerm);
            touchAsync(touched, longTerm, facts);
            String context = format(working, shortTerm, longTerm, facts);
            int maxChars = Math.max(200, cfg.getContextMaxChars());
            return context.length() <= maxChars ? context : context.substring(0, maxChars) + "\n…（记忆上下文已截断）";
        } catch (RuntimeException e) {
            // 记忆检索失败不能影响正常对话
            log.warn("检索 Agent 记忆失败 userId={}, sessionId={}: {}", userId, sessionId, e.getMessage());
            return "";
        }
    }

    /** 当前会话的工作记忆（每个会话一条，记录最近任务与结果） */
    private List<AgentMemory> loadWorking(Long userId, Long sessionId) {
        if (sessionId == null) {
            return List.of();
        }
        QueryWrapper<AgentMemory> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId)
                .eq("memory_type", MemoryTypes.WORKING)
                .eq("session_id", sessionId)
                .orderByDesc("update_time")
                .orderByDesc("id")
                .last("LIMIT 1");
        List<AgentMemory> list = mapper.selectList(wrapper);
        return list.isEmpty() ? List.of() : List.of(list.get(0));
    }

    /**
     * 当前会话最近的短期记忆：优先读内存缓存，未命中再查数据库。
     * <p>
     * 双轨设计：内存缓存负责"快"（本进程刚发生的对话立即可见），
     * 数据库负责"久"（进程重启、多实例、缓存被 LRU 淘汰后仍能恢复上下文）。
     * 缓存派生出的对象没有 id，访问计数刷新会自动跳过（见 collectIds）。
     */
    private List<AgentMemory> loadShortTerm(Long userId, Long sessionId, MemorySettingsVO cfg) {
        if (sessionId == null) {
            return List.of();
        }
        List<ShortTermMemoryCache.Round> cached = shortTermCache.recent(userId, sessionId);
        if (!cached.isEmpty()) {
            List<AgentMemory> fromCache = new ArrayList<>(cached.size());
            for (ShortTermMemoryCache.Round round : cached) {
                AgentMemory memory = new AgentMemory();
                memory.setMemoryType(MemoryTypes.SHORT_TERM);
                memory.setSessionId(sessionId);
                memory.setContent("用户：" + round.userInput()
                        + (round.reply().isBlank() ? "" : "\n助手：" + round.reply()));
                memory.setImportance(2);
                fromCache.add(memory);
            }
            return fromCache;
        }
        // 缓存未命中（重启/多实例/会话被淘汰）：回落到数据库，行为与改造前一致
        QueryWrapper<AgentMemory> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId)
                .eq("memory_type", MemoryTypes.SHORT_TERM)
                .eq("session_id", sessionId)
                .orderByDesc("create_time")
                .orderByDesc("id")
                .last("LIMIT " + Math.max(1, cfg.getContextShortTermLimit()));
        List<AgentMemory> list = new ArrayList<>(mapper.selectList(wrapper));
        Collections.reverse(list);
        return list;
    }

    /**
     * 按关键词检索长期偏好或关键信息。
     * <p>
     * 只取未过期的记录（永久 / 无过期时间 / 未到期），按永久、重要度、最近访问倒序。
     * 关键词无命中时回退到"最重要/最近"的记录，保证老用户即使换了话题也有基本记忆。
     *
     * @param allowFallback 是否允许关键词无命中时回退（避免递归时再次回退）
     */
    private List<AgentMemory> loadRelevant(Long userId, String memoryType, String query,
                                           int limit, boolean allowFallback) {
        int size = Math.max(1, limit);
        LocalDateTime now = LocalDateTime.now();
        QueryWrapper<AgentMemory> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId)
                .eq("memory_type", memoryType)
                .and(w -> w.eq("permanent", 1)
                        .or().isNull("expire_time")
                        .or().gt("expire_time", now));

        List<String> tokens = queryTokens(query);
        if (!tokens.isEmpty()) {
            // 注意：第一个条件不能以 or() 开头，否则拼出的 SQL 会变成 "AND ( OR ... )"
            wrapper.and(w -> {
                for (int i = 0; i < tokens.size(); i++) {
                    String token = tokens.get(i);
                    if (i > 0) {
                        w.or();
                    }
                    w.like("content", token).or().like("keywords", token);
                }
            });
        }
        wrapper.orderByDesc("permanent")
                .orderByDesc("importance")
                .orderByDesc("last_access_time")
                .orderByDesc("update_time")
                .last("LIMIT " + size);

        List<AgentMemory> list = mapper.selectList(wrapper);
        if (list.isEmpty() && allowFallback && !tokens.isEmpty()) {
            return loadRelevant(userId, memoryType, null, size, false);
        }
        // 轻量语义过滤：相关度 = 关键词命中率 70% + 重要度 30%，低于阈值的不注入。
        // 阈值默认为 0（不过滤），保持改造前的召回行为；ROOT 可在设置中心调高。
        int threshold = Math.max(0, Math.min(100, config().getRetrievalThreshold()));
        if (threshold > 0 && !tokens.isEmpty() && !list.isEmpty()) {
            List<AgentMemory> filtered = list.stream()
                    .filter(memory -> relevanceScore(memory, tokens) >= threshold)
                    .collect(Collectors.toList());
            // 全部低于阈值时保留原结果：宁可多注入，也不要让"阈值调高后完全失忆"
            if (!filtered.isEmpty()) {
                return filtered;
            }
        }
        return list;
    }

    /**
     * 轻量相关度打分（0~100），不依赖向量模型：
     * <ul>
     *   <li>关键词命中率占 70 分：命中的检索词越多分越高；</li>
     *   <li>记忆重要度占 30 分：importance 0~10 线性映射到 0~30。</li>
     * </ul>
     * 该分数只用于"是否注入"的阈值过滤，不改变数据库排序结果。
     */
    private double relevanceScore(AgentMemory memory, List<String> tokens) {
        if (memory == null || tokens == null || tokens.isEmpty()) {
            return 100D;
        }
        String text = ((memory.getContent() == null ? "" : memory.getContent()) + " "
                + (memory.getKeywords() == null ? "" : memory.getKeywords())).toLowerCase();
        int hits = 0;
        for (String token : tokens) {
            if (token != null && !token.isBlank() && text.contains(token.toLowerCase())) {
                hits++;
            }
        }
        double keywordScore = hits * 70D / tokens.size();
        int importance = memory.getImportance() == null ? 0 : Math.min(memory.getImportance(), 10);
        return Math.min(100D, keywordScore + importance * 3D);
    }

    /** 从用户输入中提取检索关键词：实体 + 按标点切分出的短片段 */
    private List<String> queryTokens(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        LinkedHashSet<String> tokens = new LinkedHashSet<>();
        Matcher matcher = TOKEN_PATTERN.matcher(query);
        while (matcher.find() && tokens.size() < MAX_QUERY_TOKENS) {
            tokens.add(matcher.group());
        }
        for (String part : query.split("[\\s，。；;！!？?、,:：()（）\\[\\]【】\"'“”]+")) {
            String token = part.trim();
            if (token.length() >= 2 && token.length() <= 12) {
                tokens.add(token);
            }
            if (tokens.size() >= MAX_QUERY_TOKENS) {
                break;
            }
        }
        return new ArrayList<>(tokens);
    }

    /** 异步刷新"访问次数/最近访问时间/过期时间"（长期偏好访问后顺延 90 天） */
    private void touchAsync(List<AgentMemory> shortTerm, List<AgentMemory> longTerm, List<AgentMemory> facts) {
        List<Long> allIds = collectIds(shortTerm, longTerm, facts);
        if (allIds.isEmpty()) {
            return;
        }
        List<Long> renewableIds = new ArrayList<>();
        for (AgentMemory memory : longTerm) {
            if (memory.getId() != null && !Integer.valueOf(1).equals(memory.getPermanent())) {
                renewableIds.add(memory.getId());
            }
        }
        LocalDateTime now = LocalDateTime.now();
        submit(() -> {
            UpdateWrapper<AgentMemory> touch = new UpdateWrapper<>();
            touch.in("id", allIds)
                    .setSql("access_count = access_count + 1")
                    .set("last_access_time", now);
            mapper.update(null, touch);
            if (!renewableIds.isEmpty()) {
                UpdateWrapper<AgentMemory> renew = new UpdateWrapper<>();
                renew.in("id", renewableIds)
                        .eq("permanent", 0)
                        .set("expire_time", now.plusDays(config().getLongTermExpireDays()));
                mapper.update(null, renew);
            }
        }, "刷新记忆访问时间失败");
    }

    /** 拼装注入模型的记忆上下文文本 */
    private String format(List<AgentMemory> working, List<AgentMemory> shortTerm,
                          List<AgentMemory> longTerm, List<AgentMemory> facts) {
        StringBuilder sb = new StringBuilder();
        sb.append("【记忆上下文】以下是与当前用户相关的历史记忆，仅供参考；若与用户本轮输入冲突，以本轮输入为准。\n");
        // 明确禁止复述历史助手回答：小模型容易把历史里错误的回答（例如"请先登录"）
        // 原样搬回来，导致本轮明明下发了工具却不调用。这里从提示词层面再兜一层。
        sb.append("历史助手回答可能不准确，禁止直接复述；涉及事实（邮箱数量、邮件/简历/岗位数据等）必须以本轮工具返回结果为准。\n");
        appendSection(sb, "【当前任务工作记忆】", working);
        // 短期记忆只注入用户提问部分：历史助手回答可能已过时或错误，注入后会被模型原样复述
        appendSection(sb, "【最近的对话（仅用户提问）】", shortTerm, true);
        appendSection(sb, "【用户长期偏好】", longTerm);
        appendSection(sb, "【关键信息】", facts);
        sb.append("【记忆上下文结束】");
        return sb.toString();
    }

    private void appendSection(StringBuilder sb, String title, List<AgentMemory> memories) {
        appendSection(sb, title, memories, false);
    }

    /**
     * 追加一个记忆分节。
     *
     * @param userOnly 为 true 时只保留短期记忆里的"用户："部分，丢弃"助手："部分
     */
    private void appendSection(StringBuilder sb, String title, List<AgentMemory> memories, boolean userOnly) {
        if (memories.isEmpty()) {
            return;
        }
        sb.append(title).append('\n');
        for (AgentMemory memory : memories) {
            String content = userOnly ? userQuestionPart(memory.getContent()) : memory.getContent();
            if (content == null || content.isBlank()) {
                continue;
            }
            sb.append("- ").append(oneLine(content, CONTEXT_ITEM_CHARS)).append('\n');
        }
    }

    /**
     * 短期记忆内容格式为"用户：xxx\n助手：yyy"。
     * <p>
     * 注入前只取用户提问部分：历史助手回答可能是错误/过时信息，直接回灌给模型会被原样复述
     * （典型表现：明明下发了 listUserMailboxes，模型却回答"请先登录邮箱账户"）。
     */
    private String userQuestionPart(String content) {
        if (content == null) {
            return "";
        }
        int idx = content.indexOf("\n助手：");
        return idx >= 0 ? content.substring(0, idx) : content;
    }

    // ==================== 对话链路：异步捕获 ====================

    @Override
    public void captureAsync(Long userId, Long sessionId, String userInput, String reply) {
        if (!config().isEnabled() || userId == null) {
            return;
        }
        submit(() -> capture(userId, sessionId, userInput, reply), "异步捕获记忆失败");
    }

    @Override
    public void capture(Long userId, Long sessionId, String userInput, String reply) {
        if (!config().isEnabled() || userId == null) {
            return;
        }
        String input = safe(userInput);
        String answer = safe(reply);
        if (input.isBlank() && answer.isBlank()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        insertShortTerm(userId, sessionId, input, answer, now);
        // 双轨：内存缓存与数据库同时写入。缓存保证下一轮立即命中，数据库保证重启后可恢复；
        // 缓存写入失败（理论上不会）也不影响数据库结果，因此不需要 try-catch 阻断流程。
        shortTermCache.append(userId, sessionId, input, answer);
        upsertWorking(userId, sessionId, input, answer, now);
        pruneShortTerm(userId, sessionId);
        for (MemoryExtractor.ExtractedMemory extracted : extractor.extract(input, answer)) {
            upsert(userId, sessionId, extracted, now);
        }
    }

    /** 写入本轮短期记忆（用户输入 + 助手回复摘要） */
    private void insertShortTerm(Long userId, Long sessionId, String input, String reply, LocalDateTime now) {
        String content = "用户：" + truncate(input, SHORT_TERM_INPUT_CHARS)
                + (reply.isBlank() ? "" : "\n助手：" + truncate(reply, SHORT_TERM_REPLY_CHARS));
        AgentMemory entity = new AgentMemory();
        entity.setUserId(userId);
        entity.setSessionId(sessionId);
        entity.setMemoryType(MemoryTypes.SHORT_TERM);
        entity.setContent(truncate(content, MAX_CONTENT_CHARS));
        entity.setKeywords(extractor.extractKeywords(input));
        entity.setImportance(2);
        entity.setPermanent(0);
        entity.setAccessCount(0);
        entity.setLastAccessTime(now);
        // 短期记忆靠"每会话只保留 N 轮"控制体量，不设置过期时间
        entity.setExpireTime(null);
        entity.setCreateTime(now);
        entity.setUpdateTime(now);
        mapper.insert(entity);
    }

    /**
     * 更新当前会话的工作记忆（P4）：每个会话只保留一条，记录最近任务与结果。
     * <p>
     * 不追加历史，只覆盖为"最新任务快照"，避免工作记忆无限膨胀；
     * 历史细节仍由短期对话记忆保留。
     */
    private void upsertWorking(Long userId, Long sessionId, String input, String reply, LocalDateTime now) {
        QueryWrapper<AgentMemory> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId)
                .eq("memory_type", MemoryTypes.WORKING);
        if (sessionId == null) {
            wrapper.isNull("session_id");
        } else {
            wrapper.eq("session_id", sessionId);
        }
        wrapper.orderByDesc("update_time").orderByDesc("id").last("LIMIT 1");
        List<AgentMemory> existingList = mapper.selectList(wrapper);
        String safeReply = reply == null ? "" : reply;
        String content = "最近任务：" + truncate(input, SHORT_TERM_INPUT_CHARS)
                + (safeReply.isBlank() ? "" : "\n最近结果：" + truncate(safeReply, SHORT_TERM_REPLY_CHARS));
        // 工作记忆顺带记录本轮出现的实体（邮箱/手机号/姓名/岗位/公司），
        // 让下一轮"这个人/这个岗位"有明确指代；实体明细仍以 KEY_FACT 记忆为准。
        String entities = extractor.extract(input, safeReply).stream()
                .filter(m -> MemoryTypes.KEY_FACT.equals(m.type()))
                .map(MemoryExtractor.ExtractedMemory::content)
                .limit(3)
                .collect(Collectors.joining("；"));
        if (!entities.isBlank()) {
            content = content + "\n相关实体：" + entities;
        }
        if (!existingList.isEmpty()) {
            AgentMemory existing = existingList.get(0);
            existing.setContent(truncate(content, MAX_CONTENT_CHARS));
            existing.setKeywords(extractor.extractKeywords(input));
            existing.setImportance(5);
            existing.setLastAccessTime(now);
            existing.setUpdateTime(now);
            mapper.updateById(existing);
            return;
        }
        AgentMemory entity = new AgentMemory();
        entity.setUserId(userId);
        entity.setSessionId(sessionId);
        entity.setMemoryType(MemoryTypes.WORKING);
        entity.setContent(truncate(content, MAX_CONTENT_CHARS));
        entity.setKeywords(extractor.extractKeywords(input));
        entity.setImportance(5);
        entity.setPermanent(0);
        entity.setAccessCount(0);
        entity.setLastAccessTime(now);
        entity.setExpireTime(null);
        entity.setCreateTime(now);
        entity.setUpdateTime(now);
        mapper.insert(entity);
    }

    /**
     * 裁剪当前会话的短期记忆：只保留最近 N 轮。
     * <p>
     * 用 {@code LIMIT N, 1000} 直接取出需要删除的旧记录，避免把整段历史读到内存；
     * 超过 1000 条的极端情况留给下一轮继续裁剪。
     */
    private void pruneShortTerm(Long userId, Long sessionId) {
        int rounds = Math.max(1, config().getShortTermRounds());
        QueryWrapper<AgentMemory> wrapper = new QueryWrapper<>();
        wrapper.select("id")
                .eq("user_id", userId)
                .eq("memory_type", MemoryTypes.SHORT_TERM);
        if (sessionId == null) {
            wrapper.isNull("session_id");
        } else {
            wrapper.eq("session_id", sessionId);
        }
        wrapper.orderByDesc("create_time").orderByDesc("id")
                .last("LIMIT " + rounds + ", 1000");
        List<AgentMemory> stale = mapper.selectList(wrapper);
        if (stale.isEmpty()) {
            return;
        }
        List<Long> ids = stale.stream().map(AgentMemory::getId).filter(Objects::nonNull).collect(Collectors.toList());
        if (!ids.isEmpty()) {
            mapper.deleteBatchIds(ids);
        }
    }

    /**
     * 抽取结果落库：同一类型 + 同一内容视为同一条记忆，更新重要度/过期时间而不是重复插入。
     * <p>
     * 重要度达到 5 的抽取结果（如"请记住…"）自动标记为永久保留，不参与 90 天清理。
     */
    private void upsert(Long userId, Long sessionId, MemoryExtractor.ExtractedMemory extracted, LocalDateTime now) {
        QueryWrapper<AgentMemory> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId)
                .eq("memory_type", extracted.type())
                .eq("content", extracted.content())
                .last("LIMIT 1");
        AgentMemory existing = mapper.selectOne(wrapper);
        boolean permanent = extracted.importance() >= 5;

        if (existing != null) {
            int importance = existing.getImportance() == null ? 0 : existing.getImportance();
            existing.setImportance(Math.max(importance, extracted.importance()));
            if (permanent) {
                existing.setPermanent(1);
            }
            existing.setUpdateTime(now);
            if (Integer.valueOf(1).equals(existing.getPermanent())) {
                existing.setExpireTime(null);
            } else if (MemoryTypes.LONG_TERM.equals(existing.getMemoryType())) {
                existing.setExpireTime(now.plusDays(config().getLongTermExpireDays()));
            }
            mapper.updateById(existing);
            return;
        }

        AgentMemory entity = new AgentMemory();
        entity.setUserId(userId);
        entity.setSessionId(sessionId);
        entity.setMemoryType(extracted.type());
        entity.setContent(extracted.content());
        entity.setKeywords(extracted.keywords());
        entity.setImportance(extracted.importance());
        entity.setPermanent(permanent ? 1 : 0);
        entity.setAccessCount(0);
        entity.setLastAccessTime(now);
        // 只有"非永久 + 长期偏好"才设置过期时间；关键信息不自动过期
        boolean expirable = !permanent && MemoryTypes.LONG_TERM.equals(extracted.type());
        entity.setExpireTime(expirable ? now.plusDays(config().getLongTermExpireDays()) : null);
        entity.setCreateTime(now);
        entity.setUpdateTime(now);
        mapper.insert(entity);
    }

    // ==================== 记忆管理 ====================

    @Override
    public PageResult<AgentMemory> list(String type, String keyword, int page, int size) {
        Long me = requireUserId();
        int pageNo = Math.max(page, 1);
        int pageSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);

        QueryWrapper<AgentMemory> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", me);
        if (type != null && !type.isBlank()) {
            if (!MemoryTypes.isValid(type)) {
                throw new BusinessException("记忆类型不合法，可选 SHORT_TERM / LONG_TERM / KEY_FACT / WORKING");
            }
            wrapper.eq("memory_type", type);
        }
        if (keyword != null && !keyword.isBlank()) {
            String search = keyword.trim();
            wrapper.and(w -> w.like("content", search).or().like("keywords", search));
        }
        wrapper.orderByDesc("permanent").orderByDesc("importance")
                .orderByDesc("update_time").orderByDesc("id");

        Page<AgentMemory> result = mapper.selectPage(new Page<>(pageNo, pageSize), wrapper);
        return new PageResult<>(pageNo, pageSize, result.getTotal(), result.getRecords());
    }

    @Override
    public AgentMemory get(Long id) {
        return requireOwned(requireUserId(), id);
    }

    @Override
    public AgentMemory update(Long id, MemoryUpdateRequest request) {
        Long me = requireUserId();
        AgentMemory entity = requireOwned(me, id);
        if (request == null) {
            throw new BusinessException("请求内容不能为空");
        }
        LocalDateTime now = LocalDateTime.now();

        if (request.getContent() != null) {
            String content = request.getContent().trim();
            if (content.isEmpty()) {
                throw new BusinessException("记忆内容不能为空");
            }
            entity.setContent(truncate(content, MAX_CONTENT_CHARS));
        }
        if (request.getImportance() != null) {
            int importance = request.getImportance();
            if (importance < 1 || importance > 5) {
                throw new BusinessException("重要度必须在 1-5 之间");
            }
            entity.setImportance(importance);
        }
        if (request.getPermanent() != null) {
            // 只接受 0/1，其他值按 0（临时）处理，避免脏数据
            int permanent = request.getPermanent() == 1 ? 1 : 0;
            entity.setPermanent(permanent);
            if (permanent == 1) {
                entity.setExpireTime(null);
            } else if (MemoryTypes.LONG_TERM.equals(entity.getMemoryType())) {
                entity.setExpireTime(now.plusDays(config().getLongTermExpireDays()));
            }
        }
        entity.setUpdateTime(now);
        mapper.updateById(entity);
        return entity;
    }

    @Override
    public void delete(Long id) {
        Long me = requireUserId();
        AgentMemory entity = requireOwned(me, id);
        mapper.deleteById(entity.getId());
        // 删除的是短期对话时同步失效内存缓存，避免"删了又被注入回来"
        if (MemoryTypes.SHORT_TERM.equals(entity.getMemoryType())) {
            shortTermCache.clearSession(entity.getUserId(), entity.getSessionId());
        }
    }

    @Override
    public List<AgentMemory> exportAll() {
        Long me = requireUserId();
        QueryWrapper<AgentMemory> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", me)
                .orderByAsc("memory_type")
                .orderByDesc("permanent")
                .orderByDesc("update_time")
                .orderByDesc("id");
        return mapper.selectList(wrapper);
    }

    @Override
    public int clearAll() {
        Long me = requireUserId();
        int removed = mapper.delete(new QueryWrapper<AgentMemory>().eq("user_id", me));
        // 数据库清空后，内存里的短期记忆也必须失效，否则下一轮仍会注入"已删除"的对话
        shortTermCache.clearAll();
        log.info("用户清空 Agent 记忆 userId={}, 删除条数={}", me, removed);
        return removed;
    }

    @Override
    public int cleanupExpired() {
        int days = Math.max(1, config().getLongTermExpireDays());
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime cutoff = now.minusDays(days);

        QueryWrapper<AgentMemory> wrapper = new QueryWrapper<>();
        wrapper.eq("memory_type", MemoryTypes.LONG_TERM)
                .eq("permanent", 0)
                .and(w -> w.lt("expire_time", now)
                        .or(x -> x.isNull("expire_time").lt("last_access_time", cutoff)));
        int removed = mapper.delete(wrapper);
        if (removed > 0) {
            log.info("清理过期 Agent 记忆完成，删除条数={}（{} 天未访问的非永久长期记忆）", removed, days);
        }
        return removed;
    }

    // ==================== 内部辅助 ====================

    /** 统一提交异步任务：队列满/执行器关闭都只记日志，绝不向对话链路抛异常 */
    private void submit(Runnable task, String errorMessage) {
        try {
            memoryExecutor.execute(() -> {
                try {
                    task.run();
                } catch (Exception e) {
                    log.warn("{}: {}", errorMessage, e.getMessage());
                }
            });
        } catch (RuntimeException e) {
            // DiscardPolicy 正常情况下不会抛异常，这里防御执行器已关闭等场景
            log.warn("{}（任务提交失败）: {}", errorMessage, e.getMessage());
        }
    }

    private List<Long> collectIds(List<AgentMemory>... groups) {
        List<Long> ids = new ArrayList<>();
        for (List<AgentMemory> group : groups) {
            for (AgentMemory memory : group) {
                if (memory.getId() != null) {
                    ids.add(memory.getId());
                }
            }
        }
        return ids;
    }

    private Long requireUserId() {
        Long userId = CurrentUserHolder.getUserId();
        if (userId == null) {
            throw new BusinessException(401, "未登录，无法访问记忆数据");
        }
        return userId;
    }

    /** 记忆归属校验：不存在或非本人一律 403，避免通过 id 越权 */
    private AgentMemory requireOwned(Long userId, Long id) {
        AgentMemory entity = id == null ? null : mapper.selectById(id);
        if (entity == null || !userId.equals(entity.getUserId())) {
            throw new BusinessException(403, "无权访问该记忆");
        }
        return entity;
    }

    /** 单行展示：压缩空白并截断，避免一条长记忆占满上下文 */
    private String oneLine(String text, int maxChars) {
        if (text == null) {
            return "";
        }
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() <= maxChars ? flat : flat.substring(0, maxChars) + "…";
    }

    private String safe(String text) {
        return text == null ? "" : text.trim();
    }

    private String truncate(String text, int maxChars) {
        if (text == null) {
            return "";
        }
        String value = text.trim();
        return value.length() <= maxChars ? value : value.substring(0, maxChars);
    }
}
