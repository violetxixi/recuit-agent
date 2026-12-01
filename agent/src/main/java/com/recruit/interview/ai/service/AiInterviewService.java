package com.recruit.interview.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.interview.ai.dto.AiInterviewPublicVO;
import com.recruit.interview.ai.dto.AiInterviewQaVO;
import com.recruit.interview.ai.dto.AiInterviewReportVO;
import com.recruit.interview.ai.dto.AiInterviewVO;
import com.recruit.interview.ai.entity.AiInterview;
import com.recruit.interview.ai.entity.AiInterviewQa;
import com.recruit.interview.ai.mapper.AiInterviewMapper;
import com.recruit.interview.ai.mapper.AiInterviewQaMapper;
import com.recruit.interview.config.AiInterviewProperties;
import com.recruit.interview.config.InterviewProperties;
import com.recruit.interview.entity.InterviewInvitation;
import com.recruit.interview.mapper.InterviewInvitationMapper;
import com.recruit.llm.entity.LlmModelConfig;
import com.recruit.llm.service.ChatModelFactory;
import com.recruit.llm.service.LlmModelService;
import com.recruit.resume.entity.JobDescription;
import com.recruit.resume.entity.Resume;
import com.recruit.resume.mapper.JobDescriptionMapper;
import com.recruit.resume.mapper.ResumeMapper;
import dev.langchain4j.model.chat.ChatModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * AI 面试官核心服务。
 * <p>
 * 业务链路（MVP）：
 * <ol>
 *   <li><b>招聘方创建场次</b>：从已有面试邀约出发，校验归属后快照简历与岗位正文，
 *       生成候选人免登录 token，返回候选人面试链接；同一邀约重复创建时复用已有场次；</li>
 *   <li><b>候选人开始面试</b>：凭 token 进入，AI 生成第 1 题，场次变为 IN_PROGRESS；</li>
 *   <li><b>逐轮作答</b>：每次提交回答后保存问答，未答满轮数时由模型结合上下文生成下一题；</li>
 *   <li><b>自动结束</b>：答满固定轮数（或候选人提前结束）后，模型按四个维度评分并生成报告。</li>
 * </ol>
 * 设计约束：
 * <ul>
 *   <li>候选人接口全部匿名，仅凭 token 鉴权，绝不返回简历/岗位正文等内部数据；</li>
 *   <li>问答写入使用条件更新（answer IS NULL、status = IN_PROGRESS）防并发重复提交；</li>
 *   <li>模型调用异常一律降级：出题回退到预置问题，评分回退为 0 分并保留原始返回，接口不抛 500；</li>
 *   <li>招聘方管理操作按 user_id 行级隔离，ROOT 也不能跨用户访问。</li>
 * </ul>
 */
@Service
public class AiInterviewService {

    private static final Logger log = LoggerFactory.getLogger(AiInterviewService.class);

    /** 允许的最小/最大提问轮数，防止配置异常导致一轮就结束或无限提问 */
    private static final int MIN_ROUNDS = 1;
    private static final int MAX_ROUNDS = 20;

    /** 简历/岗位正文快照上限，避免超长文本撑爆提示词 */
    private static final int SNAPSHOT_MAX_LENGTH = 6000;

    /** 出题时携带的历史问答上限 */
    private static final int QUESTION_HISTORY_MAX_LENGTH = 5000;

    /** 评分时携带的历史问答上限 */
    private static final int SCORE_HISTORY_MAX_LENGTH = 9000;

    /** 评分兜底时保留的模型原始返回长度 */
    private static final int SUMMARY_MAX_LENGTH = 4000;

    private final AiInterviewMapper interviewMapper;
    private final AiInterviewQaMapper qaMapper;
    private final InterviewInvitationMapper invitationMapper;
    private final ResumeMapper resumeMapper;
    private final JobDescriptionMapper jobMapper;
    private final LlmModelService llmModelService;
    private final ChatModelFactory chatModelFactory;
    private final AiInterviewProperties properties;
    private final InterviewProperties interviewProperties;
    private final ObjectMapper objectMapper;

    public AiInterviewService(AiInterviewMapper interviewMapper,
                              AiInterviewQaMapper qaMapper,
                              InterviewInvitationMapper invitationMapper,
                              ResumeMapper resumeMapper,
                              JobDescriptionMapper jobMapper,
                              LlmModelService llmModelService,
                              ChatModelFactory chatModelFactory,
                              AiInterviewProperties properties,
                              InterviewProperties interviewProperties,
                              ObjectMapper objectMapper) {
        this.interviewMapper = interviewMapper;
        this.qaMapper = qaMapper;
        this.invitationMapper = invitationMapper;
        this.resumeMapper = resumeMapper;
        this.jobMapper = jobMapper;
        this.llmModelService = llmModelService;
        this.chatModelFactory = chatModelFactory;
        this.properties = properties;
        this.interviewProperties = interviewProperties;
        this.objectMapper = objectMapper;
    }

    // ==================== 招聘方（需登录） ====================

    /**
     * 为指定面试邀约创建（或复用）AI 面试场次。
     * <p>
     * 复用规则：已创建 / 进行中且未过期 → 直接返回现有场次；
     * 已完成 → 返回现有场次与报告；已取消 / 已过期 → 原地重置为新场次（清理旧问答与评分）。
     *
     * @param invitationId 面试邀约 id
     * @return 场次详情（含候选人面试链接）
     */
    @Transactional(rollbackFor = Exception.class)
    public AiInterviewVO createOrReuse(Long invitationId) {
        Long userId = currentUserId();
        InterviewInvitation invitation = requireOwnedInvitation(invitationId, userId);
        AiInterview interview = ensureSession(invitation);
        return toAdminVO(interview, loadQaList(interview.getId()));
    }

    /**
     * 供「面试邀约邮件」使用：确保该邀约存在可用的 AI 面试场次，并返回候选人免登录链接。
     * <p>
     * 与 {@link #createOrReuse(Long)} 的区别：
     * <ul>
     *   <li>不做登录校验——邀约邮件可能在自动匹配等无 SecurityContext 的线程中发送；</li>
     *   <li>任何异常（如招聘方尚未激活模型）只记录日志并返回 null，<b>绝不阻断邀约邮件发送</b>。</li>
     * </ul>
     *
     * @param invitation 已完成落库的面试邀约（必须已有 id）
     * @return 候选人面试链接；生成失败时返回 null，邮件正文将不展示该模块
     */
    public String ensureRoomUrlForInvitation(InterviewInvitation invitation) {
        if (invitation == null || invitation.getId() == null) {
            return null;
        }
        try {
            LocalDateTime now = LocalDateTime.now();
            AiInterview existing = findByInvitation(invitation.getId());
            if (existing != null) {
                String status = existing.getStatus();
                // 已取消：尊重招聘方的取消决定，不因重发邀约而悄悄复活
                // 已完成：候选人已做过 AI 面试，本次邀约邮件无需再次引导
                if (AiInterview.STATUS_CANCELLED.equals(status) || AiInterview.STATUS_COMPLETED.equals(status)) {
                    return null;
                }
                if (AiInterview.STATUS_CREATED.equals(status) || AiInterview.STATUS_IN_PROGRESS.equals(status)) {
                    if (!ensureNotExpired(existing)) {
                        return buildRoomUrl(existing.getToken());
                    }
                }
                // 已过期：重置为新场次，重新计算有效期
                resetInterview(existing, invitation, now);
                return buildRoomUrl(existing.getToken());
            }
            resolveModel(invitation.getUserId());
            AiInterview created = buildInterview(invitation, now);
            interviewMapper.insert(created);
            return buildRoomUrl(created.getToken());
        } catch (DuplicateKeyException e) {
            // 并发创建（如招聘方同时点击「AI 面试」）：唯一键兜底后回查已创建的场次
            AiInterview existing = findByInvitation(invitation.getId());
            return existing == null ? null : buildRoomUrl(existing.getToken());
        } catch (Exception e) {
            log.warn("生成 AI 面试链接失败，本次邀约邮件不附带链接 invitationId={}, error={}",
                    invitation.getId(), e.getMessage());
            return null;
        }
    }

    /**
     * 创建或复用场次（内部逻辑，不校验登录身份，调用方负责归属校验）。
     * <p>
     * 复用规则：已完成 → 直接返回（候选人可查看报告）；
     * 已创建/进行中且未过期 → 返回原场次；已取消/已过期 → 原地重置为新场次。
     */
    private AiInterview ensureSession(InterviewInvitation invitation) {
        LocalDateTime now = LocalDateTime.now();
        AiInterview existing = findByInvitation(invitation.getId());
        if (existing != null) {
            if (AiInterview.STATUS_COMPLETED.equals(existing.getStatus())) {
                return existing;
            }
            if (AiInterview.STATUS_CREATED.equals(existing.getStatus())
                    || AiInterview.STATUS_IN_PROGRESS.equals(existing.getStatus())) {
                // 未过期的活跃场次直接复用；已过期的走下方重置逻辑
                if (!ensureNotExpired(existing)) {
                    return existing;
                }
            }
            // CANCELLED / EXPIRED：原地重置，避免 unique(invitation_id) 冲突
            resetInterview(existing, invitation, now);
            return existing;
        }

        // 新场次必须有可用模型：否则候选人进入后无法出题与评分，提前失败更友好
        resolveModel(invitation.getUserId());
        AiInterview created = buildInterview(invitation, now);
        interviewMapper.insert(created);
        return created;
    }

    /**
     * 是否存在尚未完成的笔试场次（不存在场次时返回 false，兼容未启用笔试的旧邀约）。
     */
    public boolean hasIncompleteWrittenTest(Long invitationId) {
        AiInterview existing = findByInvitation(invitationId);
        return existing != null && !AiInterview.STATUS_COMPLETED.equals(existing.getStatus());
    }

    /**
     * 查询指定邀约的 AI 面试场次详情（含问答与报告）；尚未创建时返回 null。
     */
    public AiInterviewVO detail(Long invitationId) {        Long userId = currentUserId();
        requireOwnedInvitation(invitationId, userId);
        AiInterview existing = findByInvitation(invitationId);
        if (existing == null) {
            return null;
        }
        ensureNotExpired(existing);
        return toAdminVO(existing, loadQaList(existing.getId()));
    }

    /**
     * 取消指定邀约的 AI 面试（候选人链接随即失效，已提交的问答保留可追溯）。
     */
    @Transactional(rollbackFor = Exception.class)
    public AiInterviewVO cancel(Long invitationId) {
        Long userId = currentUserId();
        requireOwnedInvitation(invitationId, userId);
        AiInterview existing = findByInvitation(invitationId);
        if (existing == null) {
            throw new BusinessException("该邀约尚未创建 AI 面试");
        }
        if (!AiInterview.STATUS_CREATED.equals(existing.getStatus())
                && !AiInterview.STATUS_IN_PROGRESS.equals(existing.getStatus())) {
            throw new BusinessException("当前状态不支持取消 AI 面试");
        }
        LocalDateTime now = LocalDateTime.now();
        UpdateWrapper<AiInterview> update = new UpdateWrapper<>();
        update.eq("id", existing.getId())
                .set("status", AiInterview.STATUS_CANCELLED)
                .set("update_time", now);
        interviewMapper.update(null, update);
        existing.setStatus(AiInterview.STATUS_CANCELLED);
        existing.setUpdateTime(now);
        return toAdminVO(existing, loadQaList(existing.getId()));
    }

    // ==================== 候选人（匿名，仅凭 token） ====================

    /**
     * 查询面试状态：欢迎页 / 进行中 / 已完成报告 / 已关闭，均通过状态字段区分。
     */
    public AiInterviewPublicVO publicState(String token) {
        AiInterview interview = requireByToken(token);
        ensureNotExpired(interview);
        return toPublicVO(interview, loadQaList(interview.getId()));
    }

    /**
     * 候选人开始面试：生成第 1 个问题并把场次推进为 IN_PROGRESS。
     * <p>
     * 幂等：已在进行中或已完成时直接返回当前状态，不会重复出题。
     */
    public AiInterviewPublicVO start(String token) {
        AiInterview interview = requireByToken(token);
        if (ensureNotExpired(interview)) {
            throw new BusinessException("面试链接已过期，请联系招聘方重新发起");
        }
        if (AiInterview.STATUS_IN_PROGRESS.equals(interview.getStatus())
                || AiInterview.STATUS_COMPLETED.equals(interview.getStatus())
                || AiInterview.STATUS_CANCELLED.equals(interview.getStatus())) {
            return toPublicVO(interview, loadQaList(interview.getId()));
        }
        if (!AiInterview.STATUS_CREATED.equals(interview.getStatus())) {
            throw new BusinessException("当前状态无法开始面试");
        }

        LocalDateTime now = LocalDateTime.now();
        int total = totalRounds(interview);
        // 先出题再改状态：出题内部已做兜底，不会因模型异常让场次卡死在「已开始但无题目」
        String question = generateQuestion(interview, 1, List.of(), total);
        UpdateWrapper<AiInterview> update = new UpdateWrapper<>();
        update.eq("id", interview.getId())
                .eq("status", AiInterview.STATUS_CREATED)
                .set("status", AiInterview.STATUS_IN_PROGRESS)
                .set("started_at", now)
                .set("current_round", 1)
                .set("answered_rounds", 0)
                .set("update_time", now);
        if (interviewMapper.update(null, update) == 0) {
            // 并发场景：另一请求已完成开始动作，直接返回最新状态
            AiInterview latest = reload(interview.getId(), interview);
            return toPublicVO(latest, loadQaList(latest.getId()));
        }
        insertQa(interview.getId(), 1, question, now);
        interview.setStatus(AiInterview.STATUS_IN_PROGRESS);
        interview.setStartedAt(now);
        interview.setCurrentRound(1);
        interview.setAnsweredRounds(0);
        return toPublicVO(interview, loadQaList(interview.getId()));
    }

    /**
     * 候选人提交当前轮回答。
     * <p>
     * 流程：校验状态与轮次 → 条件更新问答（answer IS NULL 防重复提交）→ 累加已答轮数
     * → 未答满则生成下一题，答满则自动评分结束。
     */
    public AiInterviewPublicVO answer(String token, String answer) {
        AiInterview interview = requireByToken(token);
        if (ensureNotExpired(interview)) {
            throw new BusinessException("面试链接已过期，请联系招聘方重新发起");
        }
        if (!AiInterview.STATUS_IN_PROGRESS.equals(interview.getStatus())) {
            throw new BusinessException("面试尚未开始或已结束，无法提交回答");
        }
        String content = normalizeAnswer(answer);
        int round = interview.getCurrentRound() == null ? 0 : interview.getCurrentRound();
        if (round <= 0) {
            throw new BusinessException("当前没有待回答的问题，请刷新页面重试");
        }
        AiInterviewQa qa = findQa(interview.getId(), round);
        if (qa == null) {
            throw new BusinessException("当前问题不存在，请刷新页面重试");
        }
        if (!isBlank(qa.getAnswer())) {
            throw new BusinessException("当前问题已提交，请刷新页面查看下一题");
        }

        LocalDateTime now = LocalDateTime.now();
        // 条件更新：只有 answer 仍为空时才写入，避免双击/并发重复提交
        UpdateWrapper<AiInterviewQa> qaUpdate = new UpdateWrapper<>();
        qaUpdate.eq("id", qa.getId())
                .isNull("answer")
                .set("answer", content)
                .set("answered_at", now);
        if (qaMapper.update(null, qaUpdate) == 0) {
            throw new BusinessException("当前问题已被提交，请刷新页面查看下一题");
        }

        int answered = (interview.getAnsweredRounds() == null ? 0 : interview.getAnsweredRounds()) + 1;
        int total = totalRounds(interview);
        UpdateWrapper<AiInterview> progress = new UpdateWrapper<>();
        progress.eq("id", interview.getId())
                .set("answered_rounds", answered)
                .set("update_time", now);
        interviewMapper.update(null, progress);
        interview.setAnsweredRounds(answered);
        qa.setAnswer(content);
        qa.setAnsweredAt(now);

        if (answered >= total) {
            // 答满固定轮数：自动结束并生成评分报告
            finishInterview(interview);
        } else {
            int nextRound = answered + 1;
            String question = generateQuestion(interview, nextRound, loadQaList(interview.getId()), total);
            insertQa(interview.getId(), nextRound, question, now);
            UpdateWrapper<AiInterview> roundUpdate = new UpdateWrapper<>();
            roundUpdate.eq("id", interview.getId())
                    .set("current_round", nextRound)
                    .set("update_time", now);
            interviewMapper.update(null, roundUpdate);
            interview.setCurrentRound(nextRound);
        }
        return toPublicVO(interview, loadQaList(interview.getId()));
    }

    /**
     * 候选人提前结束面试并生成报告（幂等：已完成时直接返回报告）。
     */
    public AiInterviewPublicVO finish(String token) {
        AiInterview interview = requireByToken(token);
        if (ensureNotExpired(interview)) {
            throw new BusinessException("面试链接已过期，请联系招聘方重新发起");
        }
        if (AiInterview.STATUS_COMPLETED.equals(interview.getStatus())) {
            return toPublicVO(interview, loadQaList(interview.getId()));
        }
        if (!AiInterview.STATUS_IN_PROGRESS.equals(interview.getStatus())) {
            throw new BusinessException("面试尚未开始，无法生成报告");
        }
        finishInterview(interview);
        return toPublicVO(interview, loadQaList(interview.getId()));
    }

    // ==================== 场次构建 ====================

    /** 组装全新场次：快照简历/岗位正文，生成 token 与有效期 */
    private AiInterview buildInterview(InterviewInvitation invitation, LocalDateTime now) {
        Resume resume = safeSelectResume(invitation.getResumeId());
        JobDescription jd = safeSelectJd(invitation.getJdId());
        AiInterview interview = new AiInterview();
        interview.setUserId(invitation.getUserId());
        interview.setInvitationId(invitation.getId());
        interview.setResumeId(invitation.getResumeId());
        interview.setJdId(invitation.getJdId());
        interview.setJdTitle(displayJdTitle(invitation, jd));
        interview.setCandidateName(displayCandidateName(invitation, resume));
        interview.setCandidateEmail(invitation.getCandidateEmail());
        interview.setToken(newToken());
        interview.setStatus(AiInterview.STATUS_CREATED);
        interview.setTotalRounds(normalizedTotalRounds());
        interview.setAnsweredRounds(0);
        interview.setCurrentRound(0);
        interview.setResumeText(buildResumeText(resume));
        interview.setJdText(buildJdText(jd));
        interview.setExpireAt(now.plusHours(Math.max(properties.getTokenTtlHours(), 1)));
        interview.setCreateTime(now);
        interview.setUpdateTime(now);
        return interview;
    }

    /**
     * 原地重置已取消/已过期的场次：换新 token、重新快照、清空进度与报告。
     * <p>
     * 必须用 UpdateWrapper 显式 set null 才能清空列：
     * MyBatis-Plus 默认的 updateById 会忽略实体中的 null 字段。
     */
    private void resetInterview(AiInterview existing, InterviewInvitation invitation, LocalDateTime now) {
        Resume resume = safeSelectResume(invitation.getResumeId());
        JobDescription jd = safeSelectJd(invitation.getJdId());
        // 旧问答不再属于新场次，直接删除（报告同样作废）
        qaMapper.delete(new QueryWrapper<AiInterviewQa>().eq("interview_id", existing.getId()));

        String token = newToken();
        String jdTitle = displayJdTitle(invitation, jd);
        String candidateName = displayCandidateName(invitation, resume);
        String resumeText = buildResumeText(resume);
        String jdText = buildJdText(jd);
        int rounds = normalizedTotalRounds();
        LocalDateTime expireAt = now.plusHours(Math.max(properties.getTokenTtlHours(), 1));

        UpdateWrapper<AiInterview> update = new UpdateWrapper<>();
        update.eq("id", existing.getId())
                .set("token", token)
                .set("status", AiInterview.STATUS_CREATED)
                .set("total_rounds", rounds)
                .set("answered_rounds", 0)
                .set("current_round", 0)
                .set("jd_title", jdTitle)
                .set("candidate_name", candidateName)
                .set("resume_text", resumeText)
                .set("jd_text", jdText)
                .set("expire_at", expireAt)
                .set("started_at", null)
                .set("finished_at", null)
                .set("score", null)
                .set("technical_score", null)
                .set("project_score", null)
                .set("communication_score", null)
                .set("fit_score", null)
                .set("summary", null)
                .set("strengths", null)
                .set("risks", null)
                .set("suggestion", null)
                .set("update_time", now);
        interviewMapper.update(null, update);

        existing.setToken(token);
        existing.setStatus(AiInterview.STATUS_CREATED);
        existing.setTotalRounds(rounds);
        existing.setAnsweredRounds(0);
        existing.setCurrentRound(0);
        existing.setJdTitle(jdTitle);
        existing.setCandidateName(candidateName);
        existing.setResumeText(resumeText);
        existing.setJdText(jdText);
        existing.setExpireAt(expireAt);
        existing.setStartedAt(null);
        existing.setFinishedAt(null);
        existing.setScore(null);
        existing.setTechnicalScore(null);
        existing.setProjectScore(null);
        existing.setCommunicationScore(null);
        existing.setFitScore(null);
        existing.setSummary(null);
        existing.setStrengths(null);
        existing.setRisks(null);
        existing.setSuggestion(null);
        existing.setUpdateTime(now);
    }

    // ==================== 出题与评分 ====================

    /**
     * 生成指定轮次的问题。
     * <p>
     * 任何异常（模型未配置、网络超时、返回空）都回退到预置问题，保证面试流程不中断。
     */
    private String generateQuestion(AiInterview interview, int round, List<AiInterviewQa> history, int total) {
        try {
            LlmModelConfig model = resolveModel(interview.getUserId());
            ChatModel chatModel = chatModelFactory.build(model);
            String raw = chatModel.chat(buildQuestionPrompt(interview, round, history, total));
            String question = cleanModelText(raw);
            if (!isBlank(question)) {
                return truncate(question, 500);
            }
        } catch (Exception e) {
            log.warn("AI 面试出题失败，使用兜底问题 interviewId={}, round={}, error={}",
                    interview.getId(), round, e.getMessage());
        }
        return fallbackQuestion(interview, round);
    }

    /**
     * 结束面试并生成评分报告。
     * <p>
     * 评分调用失败或返回格式非法时兜底为 0 分，summary 保留模型原始返回，绝不抛出异常。
     */
    private void finishInterview(AiInterview interview) {
        List<AiInterviewQa> qaList = loadQaList(interview.getId());
        ScoringResult result = scoreInterview(interview, qaList);
        LocalDateTime now = LocalDateTime.now();

        UpdateWrapper<AiInterview> update = new UpdateWrapper<>();
        update.eq("id", interview.getId())
                .eq("status", AiInterview.STATUS_IN_PROGRESS)
                .set("status", AiInterview.STATUS_COMPLETED)
                .set("score", BigDecimal.valueOf(result.total))
                .set("technical_score", result.technical)
                .set("project_score", result.project)
                .set("communication_score", result.communication)
                .set("fit_score", result.fit)
                .set("summary", result.summary)
                .set("strengths", result.strengths)
                .set("risks", result.risks)
                .set("suggestion", result.suggestion)
                .set("finished_at", now)
                .set("update_time", now);
        if (interviewMapper.update(null, update) == 0) {
            // 并发：另一请求已完成评分，以数据库中的结果为准
            AiInterview latest = reload(interview.getId(), interview);
            copyReport(latest, interview);
            return;
        }
        interview.setStatus(AiInterview.STATUS_COMPLETED);
        interview.setScore(BigDecimal.valueOf(result.total));
        interview.setTechnicalScore(result.technical);
        interview.setProjectScore(result.project);
        interview.setCommunicationScore(result.communication);
        interview.setFitScore(result.fit);
        interview.setSummary(result.summary);
        interview.setStrengths(result.strengths);
        interview.setRisks(result.risks);
        interview.setSuggestion(result.suggestion);
        interview.setFinishedAt(now);
        interview.setUpdateTime(now);
    }

    /** 调用模型评分；失败降级为 0 分兜底结果 */
    private ScoringResult scoreInterview(AiInterview interview, List<AiInterviewQa> qaList) {
        String raw = null;
        try {
            LlmModelConfig model = resolveModel(interview.getUserId());
            ChatModel chatModel = chatModelFactory.build(model);
            raw = chatModel.chat(buildScorePrompt(interview, qaList));
        } catch (Exception e) {
            log.warn("AI 面试评分调用失败 interviewId={}, error={}", interview.getId(), e.getMessage());
        }
        if (isBlank(raw)) {
            return emptyScoring("AI 评分服务暂时不可用，已保留完整问答记录，请招聘方人工评估。");
        }
        ScoringResult parsed = parseScoring(raw);
        if (parsed == null) {
            log.warn("AI 面试评分结果解析失败，使用兜底结果 interviewId={}", interview.getId());
            return emptyScoring(truncate(raw, SUMMARY_MAX_LENGTH));
        }
        return parsed;
    }

    /**
     * 解析模型返回的严格 JSON；无法解析时返回 null 由调用方兜底。
     * 兼容模型偶尔包裹 markdown 代码块或前后附带说明文字的情况。
     */
    private ScoringResult parseScoring(String raw) {
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            ScoringPayload payload = objectMapper.readValue(raw.substring(start, end + 1), ScoringPayload.class);
            if (payload == null) {
                return null;
            }
            int technical = clamp(payload.technical, 0, 25);
            int project = clamp(payload.project, 0, 25);
            int communication = clamp(payload.communication, 0, 25);
            int fit = clamp(payload.fit, 0, 25);
            int total = payload.total == null
                    ? technical + project + communication + fit
                    : clamp(payload.total, 0, 100);
            return new ScoringResult(total, technical, project, communication, fit,
                    trimToNull(payload.summary, SUMMARY_MAX_LENGTH),
                    trimToNull(payload.strengths, 1000),
                    trimToNull(payload.risks, 1000),
                    trimToNull(payload.suggestion, 1000));
        } catch (Exception e) {
            log.debug("解析 AI 面试评分 JSON 失败：{}", e.getMessage());
            return null;
        }
    }

    /** 出题提示词：岗位 + 简历快照 + 历史问答，要求一次只问一个问题 */
    private String buildQuestionPrompt(AiInterview interview, int round, List<AiInterviewQa> history, int total) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("你是一名专业、友好的 AI 面试官，正在面试岗位「")
                .append(nvl(interview.getJdTitle(), "招聘岗位")).append("」的候选人。\n");
        prompt.append("【候选人简历摘要】\n").append(nvl(interview.getResumeText(), "（未提供）")).append("\n");
        prompt.append("【岗位要求】\n").append(nvl(interview.getJdText(), "（未提供）")).append("\n");
        prompt.append("【已完成的问答】\n");
        String historyText = buildHistory(history, QUESTION_HISTORY_MAX_LENGTH);
        prompt.append(isBlank(historyText) ? "（暂无）" : historyText).append("\n");
        prompt.append("【本轮任务】\n");
        prompt.append("这是第 ").append(round).append("/").append(total).append(" 轮提问。\n");
        prompt.append("要求：\n");
        prompt.append("1. 只提出一个面试问题，不要输出序号、解释、前缀或任何多余内容；\n");
        prompt.append("2. 结合岗位要求与候选人简历，问题由浅入深；\n");
        prompt.append("3. 如果上一轮回答中有值得追问的细节，请针对该细节追问；\n");
        prompt.append("4. 使用中文，问题控制在 120 字以内。");
        return prompt.toString();
    }

    /** 评分提示词：要求严格 JSON，四个维度各 0-25 分 */
    private String buildScorePrompt(AiInterview interview, List<AiInterviewQa> qaList) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("你是一名资深面试评估专家，请根据以下 AI 面试记录对候选人进行评分。\n");
        prompt.append("【岗位】").append(nvl(interview.getJdTitle(), "招聘岗位")).append("\n");
        prompt.append("【岗位要求】\n").append(nvl(interview.getJdText(), "（未提供）")).append("\n");
        prompt.append("【候选人简历摘要】\n").append(nvl(interview.getResumeText(), "（未提供）")).append("\n");
        prompt.append("【面试问答】\n");
        String historyText = buildHistory(qaList, SCORE_HISTORY_MAX_LENGTH);
        prompt.append(isBlank(historyText) ? "（候选人未作答）" : historyText).append("\n");
        prompt.append("【评分要求】\n");
        prompt.append("1. 四个维度各 0-25 分：专业能力 technical、项目经验 project、沟通表达 communication、岗位匹配 fit；\n");
        prompt.append("2. total 为四个维度之和（0-100）；\n");
        prompt.append("3. strengths（优点）、risks（风险与不足）、suggestion（后续建议）、summary（总体评价）使用中文，各不超过 200 字；\n");
        prompt.append("4. 只输出一个严格 JSON 对象，不要 markdown 代码块，不要任何多余文字，格式：\n");
        prompt.append("{\"technical\":0,\"project\":0,\"communication\":0,\"fit\":0,\"total\":0,")
                .append("\"strengths\":\"\",\"risks\":\"\",\"suggestion\":\"\",\"summary\":\"\"}");
        return prompt.toString();
    }

    /** 把问答记录拼成提示词上下文，超过长度上限时截断 */
    private String buildHistory(List<AiInterviewQa> qaList, int maxLength) {
        if (qaList == null || qaList.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (AiInterviewQa qa : qaList) {
            if (qa == null || isBlank(qa.getQuestion())) {
                continue;
            }
            sb.append("第").append(qa.getRoundNo() == null ? 0 : qa.getRoundNo()).append("轮\n");
            sb.append("问：").append(qa.getQuestion().trim()).append("\n");
            if (!isBlank(qa.getAnswer())) {
                sb.append("答：").append(qa.getAnswer().trim()).append("\n");
            }
            if (sb.length() >= maxLength) {
                break;
            }
        }
        return truncate(sb.toString(), maxLength);
    }

    /** 兜底问题：模型不可用时仍能保证面试流程完整 */
    private String fallbackQuestion(AiInterview interview, int round) {
        String jdTitle = nvl(interview.getJdTitle(), "该岗位");
        switch (round) {
            case 1:
                return "请先做一个简短的自我介绍，重点说明你与「" + jdTitle + "」相关的经历。";
            case 2:
                return "请介绍一个你主导或深度参与的项目，说明你的职责、技术方案和最终成果。";
            case 3:
                return "在过往工作中，你遇到过最有挑战的技术问题是什么？你是如何定位并解决的？";
            case 4:
                return "请结合「" + jdTitle + "」的任职要求，谈谈你最匹配的能力，并举一个具体例子。";
            case 5:
                return "如果入职后承担一个紧急且需求不明确的任务，你会如何推进？";
            default:
                return "请谈谈你未来三年的职业规划，以及你希望在这个岗位上获得什么成长。";
        }
    }

    // ==================== 视图转换 ====================

    /** 管理端视图：包含场次信息、候选人链接、问答与报告 */
    private AiInterviewVO toAdminVO(AiInterview interview, List<AiInterviewQa> qaList) {
        AiInterviewVO vo = new AiInterviewVO();
        vo.setId(interview.getId());
        vo.setInvitationId(interview.getInvitationId());
        vo.setResumeId(interview.getResumeId());
        vo.setJdId(interview.getJdId());
        vo.setJdTitle(interview.getJdTitle());
        vo.setCandidateName(interview.getCandidateName());
        vo.setCandidateEmail(interview.getCandidateEmail());
        vo.setStatus(interview.getStatus());
        vo.setTotalRounds(totalRounds(interview));
        vo.setAnsweredRounds(interview.getAnsweredRounds() == null ? 0 : interview.getAnsweredRounds());
        vo.setCurrentRound(interview.getCurrentRound() == null ? 0 : interview.getCurrentRound());
        vo.setExpireAt(interview.getExpireAt());
        vo.setStartedAt(interview.getStartedAt());
        vo.setFinishedAt(interview.getFinishedAt());
        vo.setRoomUrl(buildRoomUrl(interview.getToken()));
        vo.setCreateTime(interview.getCreateTime());
        vo.setQaList(toQaVOs(qaList));
        if (AiInterview.STATUS_COMPLETED.equals(interview.getStatus())) {
            vo.setReport(toReport(interview));
        }
        return vo;
    }

    /** 候选人视图：只暴露面试所需的最小信息，不返回简历/岗位正文与候选人邮箱 */
    private AiInterviewPublicVO toPublicVO(AiInterview interview, List<AiInterviewQa> qaList) {
        AiInterviewPublicVO vo = new AiInterviewPublicVO();
        vo.setCandidateName(isBlank(interview.getCandidateName()) ? "候选人" : interview.getCandidateName());
        vo.setJdTitle(interview.getJdTitle());
        vo.setStatus(interview.getStatus());
        vo.setTotalRounds(totalRounds(interview));
        vo.setAnsweredRounds(interview.getAnsweredRounds() == null ? 0 : interview.getAnsweredRounds());
        vo.setCurrentRound(interview.getCurrentRound() == null ? 0 : interview.getCurrentRound());
        vo.setExpireAt(interview.getExpireAt());
        vo.setStartedAt(interview.getStartedAt());
        vo.setFinishedAt(interview.getFinishedAt());
        vo.setQaList(toQaVOs(qaList));
        if (AiInterview.STATUS_IN_PROGRESS.equals(interview.getStatus())) {
            // 当前问题取「未作答轮次中最大的一轮」，避免历史脏数据导致取错
            vo.setCurrentQuestion(qaList.stream()
                    .filter(qa -> qa != null && isBlank(qa.getAnswer()))
                    .max(Comparator.comparingInt(qa -> qa.getRoundNo() == null ? 0 : qa.getRoundNo()))
                    .map(AiInterviewQa::getQuestion)
                    .orElse(null));
        }
        if (AiInterview.STATUS_COMPLETED.equals(interview.getStatus())) {
            vo.setReport(toReport(interview));
        }
        return vo;
    }

    private List<AiInterviewQaVO> toQaVOs(List<AiInterviewQa> qaList) {
        if (qaList == null || qaList.isEmpty()) {
            return new ArrayList<>();
        }
        return qaList.stream().map(qa -> {
            AiInterviewQaVO vo = new AiInterviewQaVO();
            vo.setRoundNo(qa.getRoundNo());
            vo.setQuestion(qa.getQuestion());
            vo.setAnswer(qa.getAnswer());
            vo.setAskedAt(qa.getAskedAt());
            vo.setAnsweredAt(qa.getAnsweredAt());
            return vo;
        }).collect(Collectors.toList());
    }

    private AiInterviewReportVO toReport(AiInterview interview) {
        AiInterviewReportVO report = new AiInterviewReportVO();
        report.setScore(interview.getScore() == null ? BigDecimal.ZERO : interview.getScore());
        report.setTechnicalScore(interview.getTechnicalScore() == null ? 0 : interview.getTechnicalScore());
        report.setProjectScore(interview.getProjectScore() == null ? 0 : interview.getProjectScore());
        report.setCommunicationScore(interview.getCommunicationScore() == null ? 0 : interview.getCommunicationScore());
        report.setFitScore(interview.getFitScore() == null ? 0 : interview.getFitScore());
        report.setSummary(interview.getSummary());
        report.setStrengths(interview.getStrengths());
        report.setRisks(interview.getRisks());
        report.setSuggestion(interview.getSuggestion());
        return report;
    }

    // ==================== 数据访问与校验 ====================

    private AiInterview findByInvitation(Long invitationId) {
        if (invitationId == null) {
            return null;
        }
        try {
            return interviewMapper.selectOne(new QueryWrapper<AiInterview>()
                    .eq("invitation_id", invitationId).last("limit 1"));
        } catch (DataAccessException e) {
            log.error("查询 AI 面试场次失败 invitationId={}", invitationId, e);
            throw new BusinessException("AI 面试场次查询失败，请稍后重试");
        }
    }

    private AiInterview requireByToken(String token) {
        if (isBlank(token)) {
            throw new BusinessException("面试链接无效");
        }
        try {
            AiInterview interview = interviewMapper.selectOne(new QueryWrapper<AiInterview>()
                    .eq("token", token.trim()).last("limit 1"));
            if (interview == null) {
                throw new BusinessException("面试链接无效或已失效");
            }
            return interview;
        } catch (DataAccessException e) {
            log.error("按 token 查询 AI 面试场次失败", e);
            throw new BusinessException("面试状态查询失败，请稍后重试");
        }
    }

    /**
     * 处理链接过期：活跃场次超过 expireAt 时置为 EXPIRED。
     *
     * @return true 表示当前已过期（含本来就是 EXPIRED）
     */
    private boolean ensureNotExpired(AiInterview interview) {
        if (AiInterview.STATUS_EXPIRED.equals(interview.getStatus())) {
            return true;
        }
        if (!AiInterview.STATUS_CREATED.equals(interview.getStatus())
                && !AiInterview.STATUS_IN_PROGRESS.equals(interview.getStatus())) {
            return false;
        }
        LocalDateTime expireAt = interview.getExpireAt();
        if (expireAt == null || !expireAt.isBefore(LocalDateTime.now())) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        UpdateWrapper<AiInterview> update = new UpdateWrapper<>();
        update.eq("id", interview.getId())
                .in("status", AiInterview.STATUS_CREATED, AiInterview.STATUS_IN_PROGRESS)
                .set("status", AiInterview.STATUS_EXPIRED)
                .set("update_time", now);
        interviewMapper.update(null, update);
        interview.setStatus(AiInterview.STATUS_EXPIRED);
        interview.setUpdateTime(now);
        return true;
    }

    private List<AiInterviewQa> loadQaList(Long interviewId) {
        if (interviewId == null) {
            return new ArrayList<>();
        }
        try {
            return qaMapper.selectList(new QueryWrapper<AiInterviewQa>()
                    .eq("interview_id", interviewId)
                    .orderByAsc("round_no"));
        } catch (DataAccessException e) {
            log.warn("查询 AI 面试问答失败 interviewId={}, error={}", interviewId, e.getMessage());
            return new ArrayList<>();
        }
    }

    private AiInterviewQa findQa(Long interviewId, int roundNo) {
        try {
            return qaMapper.selectOne(new QueryWrapper<AiInterviewQa>()
                    .eq("interview_id", interviewId)
                    .eq("round_no", roundNo)
                    .last("limit 1"));
        } catch (DataAccessException e) {
            log.warn("查询 AI 面试问答失败 interviewId={}, round={}, error={}", interviewId, roundNo, e.getMessage());
            return null;
        }
    }

    private void insertQa(Long interviewId, int roundNo, String question, LocalDateTime now) {
        AiInterviewQa qa = new AiInterviewQa();
        qa.setInterviewId(interviewId);
        qa.setRoundNo(roundNo);
        qa.setQuestion(question);
        qa.setAskedAt(now);
        qa.setCreateTime(now);
        qaMapper.insert(qa);
    }

    private AiInterview reload(Long id, AiInterview fallback) {
        try {
            AiInterview latest = interviewMapper.selectById(id);
            return latest == null ? fallback : latest;
        } catch (DataAccessException e) {
            log.warn("重新读取 AI 面试场次失败 id={}, error={}", id, e.getMessage());
            return fallback;
        }
    }

    /** 并发完成评分时，把数据库中的最终报告同步回本地对象用于响应 */
    private void copyReport(AiInterview source, AiInterview target) {
        if (source == null) {
            return;
        }
        target.setStatus(source.getStatus());
        target.setScore(source.getScore());
        target.setTechnicalScore(source.getTechnicalScore());
        target.setProjectScore(source.getProjectScore());
        target.setCommunicationScore(source.getCommunicationScore());
        target.setFitScore(source.getFitScore());
        target.setSummary(source.getSummary());
        target.setStrengths(source.getStrengths());
        target.setRisks(source.getRisks());
        target.setSuggestion(source.getSuggestion());
        target.setFinishedAt(source.getFinishedAt());
    }

    private Resume safeSelectResume(Long resumeId) {
        if (resumeId == null) {
            return null;
        }
        try {
            return resumeMapper.selectById(resumeId);
        } catch (DataAccessException e) {
            log.warn("查询简历失败 resumeId={}, error={}", resumeId, e.getMessage());
            return null;
        }
    }

    private JobDescription safeSelectJd(Long jdId) {
        if (jdId == null) {
            return null;
        }
        try {
            return jobMapper.selectById(jdId);
        } catch (DataAccessException e) {
            log.warn("查询岗位失败 jdId={}, error={}", jdId, e.getMessage());
            return null;
        }
    }

    private InterviewInvitation requireOwnedInvitation(Long invitationId, Long userId) {
        if (invitationId == null) {
            throw new BusinessException("面试邀约 id 不能为空");
        }
        InterviewInvitation invitation;
        try {
            invitation = invitationMapper.selectById(invitationId);
        } catch (DataAccessException e) {
            log.error("查询面试邀约失败 id={}", invitationId, e);
            throw new BusinessException("面试邀约查询失败，请稍后重试");
        }
        if (invitation == null) {
            throw new BusinessException("面试邀约不存在");
        }
        if (!userId.equals(invitation.getUserId())) {
            throw new BusinessException(403, "无权访问该面试邀约");
        }
        return invitation;
    }

    private Long currentUserId() {
        Long userId = CurrentUserHolder.getUserId();
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        return userId;
    }

    /** 解析用户可用模型；无可用模型时提示先激活模型（候选人端同样按招聘方用户解析） */
    private LlmModelConfig resolveModel(Long userId) {
        LlmModelConfig model = llmModelService.resolveActiveModelForUser(userId);
        if (model == null) {
            throw new BusinessException("请先在「模型管理」中录入并激活一个模型，再发起 AI 面试");
        }
        return model;
    }

    // ==================== 文本构建 ====================

    private String buildResumeText(Resume resume) {
        if (resume == null) {
            return "（未提供简历信息）";
        }
        if (!isBlank(resume.getRawText())) {
            return truncate(resume.getRawText().trim(), SNAPSHOT_MAX_LENGTH);
        }
        StringBuilder sb = new StringBuilder();
        appendLine(sb, "姓名", resume.getName());
        appendLine(sb, "最高学历", resume.getEducation());
        appendLine(sb, "毕业院校", resume.getSchool());
        appendLine(sb, "专业", resume.getMajor());
        if (resume.getWorkYears() != null) {
            sb.append("工作年限：").append(resume.getWorkYears().stripTrailingZeros().toPlainString()).append(" 年\n");
        }
        appendLine(sb, "技能标签", resume.getSkills());
        appendLine(sb, "工作经历", resume.getWorkExperience());
        return sb.isEmpty() ? "（未提供简历信息）" : truncate(sb.toString().trim(), SNAPSHOT_MAX_LENGTH);
    }

    private String buildJdText(JobDescription jd) {
        if (jd == null) {
            return "（未提供岗位信息）";
        }
        StringBuilder sb = new StringBuilder();
        appendLine(sb, "岗位名称", jd.getTitle());
        appendLine(sb, "所属部门", jd.getDepartment());
        appendLine(sb, "岗位职责", jd.getResponsibilities());
        appendLine(sb, "任职要求", jd.getRequirements());
        if (sb.isEmpty() && !isBlank(jd.getRawContent())) {
            sb.append(jd.getRawContent().trim());
        }
        return sb.isEmpty() ? "（未提供岗位信息）" : truncate(sb.toString().trim(), SNAPSHOT_MAX_LENGTH);
    }

    private String displayCandidateName(InterviewInvitation invitation, Resume resume) {
        if (!isBlank(invitation.getCandidateName())) {
            return invitation.getCandidateName().trim();
        }
        if (resume != null && !isBlank(resume.getName())) {
            return resume.getName().trim();
        }
        return "候选人";
    }

    private String displayJdTitle(InterviewInvitation invitation, JobDescription jd) {
        if (jd != null && !isBlank(jd.getTitle())) {
            return jd.getTitle().trim();
        }
        if (!isBlank(invitation.getJdTitle())) {
            return invitation.getJdTitle().trim();
        }
        return "招聘岗位";
    }

    private String buildRoomUrl(String token) {
        String base = interviewProperties.getCandidatePageBaseUrl();
        if (isBlank(base)) {
            base = "http://localhost:5173";
        }
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/interview/room?token=" + token;
    }

    private int normalizedTotalRounds() {
        int rounds = properties.getTotalRounds();
        if (rounds < MIN_ROUNDS) {
            rounds = MIN_ROUNDS;
        }
        if (rounds > MAX_ROUNDS) {
            rounds = MAX_ROUNDS;
        }
        return rounds;
    }

    private int totalRounds(AiInterview interview) {
        Integer rounds = interview.getTotalRounds();
        if (rounds == null || rounds < MIN_ROUNDS) {
            return Math.max(MIN_ROUNDS, Math.min(properties.getTotalRounds(), MAX_ROUNDS));
        }
        return Math.min(rounds, MAX_ROUNDS);
    }

    private String normalizeAnswer(String answer) {
        if (isBlank(answer)) {
            throw new BusinessException("请填写回答内容");
        }
        String text = answer.trim();
        int max = Math.max(properties.getAnswerMaxLength(), 100);
        if (text.length() > max) {
            throw new BusinessException("回答不能超过 " + max + " 个字");
        }
        return text;
    }

    private String newToken() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    /** 清理模型输出：去掉 markdown 代码块、引号与「问题：」前缀 */
    private String cleanModelText(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (text.startsWith("```")) {
            text = text.replaceAll("^```[a-zA-Z]*\\s*", "").replaceAll("\\s*```$", "").trim();
        }
        if (text.startsWith("问题：")) {
            text = text.substring(3).trim();
        }
        if (text.length() > 1 && text.startsWith("\"") && text.endsWith("\"")) {
            text = text.substring(1, text.length() - 1).trim();
        }
        return text;
    }

    private void appendLine(StringBuilder sb, String label, String value) {
        if (!isBlank(value)) {
            sb.append(label).append("：").append(value.trim()).append("\n");
        }
    }

    private ScoringResult emptyScoring(String summary) {
        return new ScoringResult(0, 0, 0, 0, 0, summary, null, null, null);
    }

    private int clamp(Integer value, int min, int max) {
        if (value == null) {
            return min;
        }
        return Math.max(min, Math.min(value, max));
    }

    private String trimToNull(String value, int maxLength) {
        if (isBlank(value)) {
            return null;
        }
        return truncate(value.trim(), maxLength);
    }

    private String truncate(String text, int maxLength) {
        if (text == null) {
            return null;
        }
        return text.length() <= maxLength ? text : text.substring(0, maxLength);
    }

    private String nvl(String value, String fallback) {
        return isBlank(value) ? fallback : value;
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    /**
     * 模型评分结果（内部结构，字段与提示词约定的 JSON 一一对应）。
     */
    private static final class ScoringResult {
        private final int total;
        private final int technical;
        private final int project;
        private final int communication;
        private final int fit;
        private final String summary;
        private final String strengths;
        private final String risks;
        private final String suggestion;

        private ScoringResult(int total, int technical, int project, int communication, int fit,
                              String summary, String strengths, String risks, String suggestion) {
            this.total = total;
            this.technical = technical;
            this.project = project;
            this.communication = communication;
            this.fit = fit;
            this.summary = summary;
            this.strengths = strengths;
            this.risks = risks;
            this.suggestion = suggestion;
        }
    }

    /**
     * 评分 JSON 载荷（Jackson 反序列化目标）。
     * 使用包装类型：模型可能缺字段，缺省时由 parseScoring 统一按 0 处理。
     */
    public static class ScoringPayload {
        private Integer technical;
        private Integer project;
        private Integer communication;
        private Integer fit;
        private Integer total;
        private String strengths;
        private String risks;
        private String suggestion;
        private String summary;

        public Integer getTechnical() { return technical; }
        public void setTechnical(Integer technical) { this.technical = technical; }

        public Integer getProject() { return project; }
        public void setProject(Integer project) { this.project = project; }

        public Integer getCommunication() { return communication; }
        public void setCommunication(Integer communication) { this.communication = communication; }

        public Integer getFit() { return fit; }
        public void setFit(Integer fit) { this.fit = fit; }

        public Integer getTotal() { return total; }
        public void setTotal(Integer total) { this.total = total; }

        public String getStrengths() { return strengths; }
        public void setStrengths(String strengths) { this.strengths = strengths; }

        public String getRisks() { return risks; }
        public void setRisks(String risks) { this.risks = risks; }

        public String getSuggestion() { return suggestion; }
        public void setSuggestion(String suggestion) { this.suggestion = suggestion; }

        public String getSummary() { return summary; }
        public void setSummary(String summary) { this.summary = summary; }
    }
}
