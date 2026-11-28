package com.recruit.interview.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.PageResult;
import com.recruit.interview.config.InterviewProperties;
import com.recruit.interview.dto.InterviewInvitationVO;
import com.recruit.interview.dto.InterviewLogVO;
import com.recruit.interview.dto.InterviewPublicResult;
import com.recruit.interview.dto.InterviewSettingVO;
import com.recruit.interview.dto.InterviewSlot;
import com.recruit.interview.entity.InterviewInvitation;
import com.recruit.interview.entity.InterviewOperationLog;
import com.recruit.interview.entity.InterviewReminderTask;
import com.recruit.interview.mapper.InterviewInvitationMapper;
import com.recruit.interview.mapper.InterviewReminderTaskMapper;
import com.recruit.interview.meeting.MeetingProvider;
import com.recruit.llm.entity.LlmModelConfig;
import com.recruit.llm.service.LlmModelService;
import com.recruit.mailbox.entity.UserMailbox;
import com.recruit.mailbox.mapper.UserMailboxMapper;
import com.recruit.resume.entity.JobDescription;
import com.recruit.resume.entity.MatchResult;
import com.recruit.resume.entity.Resume;
import com.recruit.resume.mapper.JobDescriptionMapper;
import com.recruit.resume.mapper.MatchResultMapper;
import com.recruit.resume.mapper.ResumeMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * AI 面试邀约核心服务。
 * <p>
 * 全流程：
 * <ol>
 *   <li><b>自动触发</b>：简历-岗位匹配结果落库后调用 {@link #tryAutoInvite}，
 *       综合评分 ≥ 用户设置的阈值（默认 85）时自动创建邀约；同一简历+岗位只创建一次；</li>
 *   <li><b>发送邀约</b>：读取招聘方默认邮箱作为面试官邮箱，向简历邮箱发送含 3 个可选时间段、
 *       确认/拒绝链接与预生成会议链接的 HTML 邮件；</li>
 *   <li><b>候选人响应</b>：确认接口写入确认时间并立即创建定时任务（面试开始前 10 分钟执行），
 *       拒绝接口更新状态；两者均为匿名访问，靠一次性 token 鉴权；</li>
 *   <li><b>管理操作</b>：列表/详情/日志/重发/取消/失败重试，全部按 user_id 隔离。</li>
 * </ol>
 * 状态流转与操作日志见 {@link InterviewInvitation}、{@link InterviewOperationLog}。
 */
@Service
public class InterviewInvitationService {

    private static final Logger log = LoggerFactory.getLogger(InterviewInvitationService.class);

    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_ERROR_LENGTH = 500;

    /** 候选时间段：未来 3 天，每天一个时段（10:00 / 14:00 / 16:00，各 1 小时） */
    private static final int[] SLOT_HOURS = {10, 14, 16};

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private final InterviewInvitationMapper invitationMapper;
    private final InterviewReminderTaskMapper taskMapper;
    private final InterviewSettingService settingService;
    private final InterviewLogService logService;
    private final InterviewMailService mailService;
    private final MeetingProvider meetingProvider;
    private final LlmModelService llmModelService;
    private final ResumeMapper resumeMapper;
    private final JobDescriptionMapper jobMapper;
    private final MatchResultMapper matchMapper;
    private final UserMailboxMapper mailboxMapper;
    private final InterviewProperties properties;
    private final ObjectMapper objectMapper;

    public InterviewInvitationService(InterviewInvitationMapper invitationMapper,
                                      InterviewReminderTaskMapper taskMapper,
                                      InterviewSettingService settingService,
                                      InterviewLogService logService,
                                      InterviewMailService mailService,
                                      MeetingProvider meetingProvider,
                                      LlmModelService llmModelService,
                                      ResumeMapper resumeMapper,
                                      JobDescriptionMapper jobMapper,
                                      MatchResultMapper matchMapper,
                                      UserMailboxMapper mailboxMapper,
                                      InterviewProperties properties,
                                      ObjectMapper objectMapper) {
        this.invitationMapper = invitationMapper;
        this.taskMapper = taskMapper;
        this.settingService = settingService;
        this.logService = logService;
        this.mailService = mailService;
        this.meetingProvider = meetingProvider;
        this.llmModelService = llmModelService;
        this.resumeMapper = resumeMapper;
        this.jobMapper = jobMapper;
        this.matchMapper = matchMapper;
        this.mailboxMapper = mailboxMapper;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    // ==================== 自动触发 ====================

    /**
     * 匹配完成后尝试自动发起面试邀约（由 {@code MatchService} 调用）。
     * <p>
     * 内部吞掉所有异常：邀约失败绝不能影响匹配主流程。返回 null 表示未创建（不满足条件/已存在/数据缺失）。
     */
    public InterviewInvitationVO tryAutoInvite(Long userId, MatchResult match, Resume resume, JobDescription jd) {
        try {
            if (userId == null || match == null || resume == null || jd == null) {
                return null;
            }
            InterviewSettingVO setting = settingService.getSettingForUser(userId);
            if (!Boolean.TRUE.equals(setting.getAutoInviteEnabled())) {
                return null;
            }
            int threshold = setting.getScoreThreshold() == null
                    ? properties.getScoreThreshold() : setting.getScoreThreshold();
            if (match.getTotalScore() == null || match.getTotalScore().doubleValue() < threshold) {
                return null;
            }
            if (isBlank(resume.getEmail())) {
                log.warn("自动邀约跳过：简历未识别到候选人邮箱 resumeId={}", resume.getId());
                return null;
            }
            if (findByResumeAndJd(resume.getId(), jd.getId()) != null) {
                // 同一简历 + 岗位只发一次，绝不重复打扰候选人
                return null;
            }
            if (!mailService.isConfigured()) {
                log.warn("自动邀约跳过：邮件服务未配置 resumeId={}", resume.getId());
                return null;
            }
            UserMailbox mailbox = findDefaultMailbox(userId);
            if (mailbox == null) {
                log.warn("自动邀约跳过：用户未绑定默认邮箱 userId={}", userId);
                return null;
            }
            InterviewInvitation invitation = createInvitation(userId, match, resume, jd, mailbox.getEmail());
            log.info("自动面试邀约已创建 invitationId={}, resumeId={}, jdId={}, score={}",
                    invitation.getId(), resume.getId(), jd.getId(), invitation.getScore());
            return toVO(invitation);
        } catch (DuplicateKeyException e) {
            log.info("面试邀约已存在，跳过重复创建 resumeId={}, jdId={}",
                    resume == null ? null : resume.getId(), jd == null ? null : jd.getId());
            return null;
        } catch (Exception e) {
            log.warn("自动面试邀约失败 resumeId={}, jdId={}, error={}",
                    resume == null ? null : resume.getId(), jd == null ? null : jd.getId(), e.getMessage());
            return null;
        }
    }

    /** 手动发起邀约（按匹配结果 id）：供关闭自动邀约后补发、或本地演示使用 */
    public InterviewInvitationVO inviteByMatch(Long matchId) {
        Long userId = currentUserId();
        if (matchId == null) {
            throw new BusinessException("请选择匹配结果");
        }
        MatchResult match = matchMapper.selectById(matchId);
        if (match == null) {
            throw new BusinessException("匹配结果不存在");
        }
        if (!userId.equals(match.getUserId())) {
            throw new BusinessException(403, "无权访问该匹配结果");
        }
        Resume resume = resumeMapper.selectById(match.getResumeId());
        if (resume == null || !userId.equals(resume.getUserId())) {
            throw new BusinessException("简历不存在或无权访问");
        }
        JobDescription jd = jobMapper.selectById(match.getJdId());
        if (jd == null || !userId.equals(jd.getUserId())) {
            throw new BusinessException("岗位不存在或无权访问");
        }
        if (isBlank(resume.getEmail())) {
            throw new BusinessException("简历未识别到候选人邮箱，无法发送面试邀约");
        }
        if (!mailService.isConfigured()) {
            throw new BusinessException("邮件服务未配置，无法发送面试邀约");
        }
        UserMailbox mailbox = findDefaultMailbox(userId);
        if (mailbox == null) {
            throw new BusinessException("请先绑定默认邮箱，用于接收面试提醒");
        }
        if (findByResumeAndJd(resume.getId(), jd.getId()) != null) {
            throw new BusinessException("该简历与岗位已存在面试邀约，请勿重复发送");
        }

        InterviewInvitation invitation;
        try {
            invitation = createInvitation(userId, match, resume, jd, mailbox.getEmail());
        } catch (DuplicateKeyException e) {
            throw new BusinessException("该简历与岗位已存在面试邀约，请勿重复发送");
        }
        InterviewInvitationVO vo = toVO(invitation);
        if (invitation.getInviteSentAt() == null) {
            throw new BusinessException("邀约已创建，但邮件发送失败：" + nvl(invitation.getLastError(), "请稍后重试"));
        }
        return vo;
    }

    // ==================== 查询 ====================

    /** 分页查询当前用户的邀约（可按状态过滤，按创建时间倒序） */
    public PageResult<InterviewInvitationVO> list(String status, int page, int size) {
        Long userId = currentUserId();
        int pageNo = Math.max(page, 1);
        int pageSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);

        QueryWrapper<InterviewInvitation> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId);
        if (!isBlank(status)) {
            wrapper.eq("status", status);
        }
        wrapper.orderByDesc("create_time").orderByDesc("id");

        try {
            Page<InterviewInvitation> result = invitationMapper.selectPage(new Page<>(pageNo, pageSize), wrapper);
            List<InterviewInvitationVO> records = result.getRecords().stream()
                    .map(this::toVO)
                    .collect(Collectors.toList());
            enrich(records);
            return new PageResult<>(pageNo, pageSize, result.getTotal(), records);
        } catch (DataAccessException e) {
            log.error("查询面试邀约失败 userId={}", userId, e);
            throw new BusinessException("面试邀约查询失败，请稍后重试");
        }
    }

    /** 邀约详情 */
    public InterviewInvitationVO detail(Long id) {
        InterviewInvitation invitation = requireOwnedInvitation(id, currentUserId());
        InterviewInvitationVO vo = toVO(invitation);
        enrich(List.of(vo));
        return vo;
    }

    /** 邀约操作日志（按时间正序） */
    public List<InterviewLogVO> logs(Long id) {
        requireOwnedInvitation(id, currentUserId());
        return logService.list(id);
    }

    // ==================== 管理操作 ====================

    /** 重新发送邀约邮件（仅待确认状态） */
    public InterviewInvitationVO resend(Long id) {
        InterviewInvitation invitation = requireOwnedInvitation(id, currentUserId());
        if (!InterviewInvitation.STATUS_PENDING_CONFIRM.equals(invitation.getStatus())) {
            throw new BusinessException("仅待确认的邀约可以重新发送");
        }
        LocalDateTime now = LocalDateTime.now();
        List<InterviewSlot> slots = readSlots(invitation);
        if (slots.isEmpty()) {
            // 时间段数据损坏时重新生成，保证邮件里始终有可选项
            slots = buildSlots();
            UpdateWrapper<InterviewInvitation> slotUpdate = new UpdateWrapper<>();
            slotUpdate.eq("id", id).set("slots_json", writeSlots(slots)).set("update_time", now);
            invitationMapper.update(null, slotUpdate);
            invitation.setSlotsJson(writeSlots(slots));
        }
        try {
            mailService.sendInvitation(invitation, slots);
        } catch (Exception e) {
            String message = truncate("邀约邮件发送失败：" + friendlyMessage(e));
            updateLastError(id, message, now);
            logService.record(id, invitation.getUserId(), InterviewOperationLog.ACTION_FAILED, message);
            throw new BusinessException(message);
        }
        updateSent(id, now);
        invitation.setInviteSentAt(now);
        invitation.setLastError(null);
        logService.record(id, invitation.getUserId(), InterviewOperationLog.ACTION_RESENT,
                "邀约邮件已重新发送至 " + maskEmail(invitation.getCandidateEmail()));
        return toVO(invitation);
    }

    /** 取消邀约（待确认 / 已确认可取消） */
    @Transactional(rollbackFor = Exception.class)
    public InterviewInvitationVO cancel(Long id) {
        InterviewInvitation invitation = requireOwnedInvitation(id, currentUserId());
        if (!InterviewInvitation.STATUS_PENDING_CONFIRM.equals(invitation.getStatus())
                && !InterviewInvitation.STATUS_CONFIRMED.equals(invitation.getStatus())) {
            throw new BusinessException("当前状态不支持取消邀约");
        }
        LocalDateTime now = LocalDateTime.now();
        invitation.setStatus(InterviewInvitation.STATUS_CANCELLED);
        invitation.setCancelledAt(now);
        invitation.setUpdateTime(now);
        invitationMapper.updateById(invitation);

        // 已生成的定时任务同步取消，避免取消后仍自动建会/发提醒
        UpdateWrapper<InterviewReminderTask> taskUpdate = new UpdateWrapper<>();
        taskUpdate.eq("invitation_id", id)
                .in("status", InterviewReminderTask.STATUS_WAITING, InterviewReminderTask.STATUS_RUNNING)
                .set("status", InterviewReminderTask.STATUS_CANCELLED)
                .set("executed_at", now)
                .set("update_time", now);
        taskMapper.update(null, taskUpdate);

        logService.record(id, invitation.getUserId(), InterviewOperationLog.ACTION_CANCELLED, "招聘方取消了面试邀约");
        return toVO(invitation);
    }

    /** 失败重试：把 FAILED 的邀约重置为 CONFIRMED，并立即重新排队任务 */
    @Transactional(rollbackFor = Exception.class)
    public InterviewInvitationVO retry(Long id) {
        InterviewInvitation invitation = requireOwnedInvitation(id, currentUserId());
        if (!InterviewInvitation.STATUS_FAILED.equals(invitation.getStatus())) {
            throw new BusinessException("仅失败的邀约可以重试");
        }
        if (invitation.getScheduledStart() == null) {
            throw new BusinessException("面试时间缺失，无法重试");
        }
        LocalDateTime now = LocalDateTime.now();
        UpdateWrapper<InterviewInvitation> update = new UpdateWrapper<>();
        update.eq("id", id)
                .set("status", InterviewInvitation.STATUS_CONFIRMED)
                .set("last_error", null)
                .set("update_time", now);
        invitationMapper.update(null, update);

        InterviewReminderTask task = findTaskByInvitation(id);
        if (task == null) {
            insertTask(invitation, now);
        } else {
            task.setStatus(InterviewReminderTask.STATUS_WAITING);
            task.setExecuteAt(now);
            task.setRetryCount(0);
            task.setLastError(null);
            task.setExecutedAt(null);
            task.setUpdateTime(now);
            taskMapper.updateById(task);
        }

        invitation.setStatus(InterviewInvitation.STATUS_CONFIRMED);
        invitation.setLastError(null);
        invitation.setUpdateTime(now);
        logService.record(id, invitation.getUserId(), InterviewOperationLog.ACTION_RETRY, "招聘方手动触发重试");
        return toVO(invitation);
    }

    // ==================== 候选人响应（匿名） ====================

    /**
     * 候选人确认面试邀约：写入选择的时间段，并立即创建「开始前 10 分钟」的定时任务。
     * <p>
     * 匿名接口，仅凭 token 鉴权；重复确认按幂等处理。
     */
    @Transactional(rollbackFor = Exception.class)
    public InterviewPublicResult confirm(String token, Integer slotIndex) {
        InterviewInvitation invitation = findByToken(token);
        if (invitation == null) {
            return InterviewPublicResult.fail("确认失败", "邀约链接无效或已被删除。");
        }
        if (InterviewInvitation.STATUS_CONFIRMED.equals(invitation.getStatus())
                || InterviewInvitation.STATUS_MEETING_CREATED.equals(invitation.getStatus())) {
            InterviewPublicResult result = InterviewPublicResult.ok("已确认", "该邀约已确认，无需重复操作。");
            fillSchedule(result, invitation);
            return result;
        }
        if (!InterviewInvitation.STATUS_PENDING_CONFIRM.equals(invitation.getStatus())) {
            return InterviewPublicResult.fail("确认失败", statusText(invitation.getStatus()));
        }

        LocalDateTime now = LocalDateTime.now();
        if (invitation.getCreateTime() != null
                && invitation.getCreateTime().plusHours(Math.max(properties.getConfirmTokenTtlHours(), 1)).isBefore(now)) {
            markExpired(invitation);
            return InterviewPublicResult.fail("邀约已过期", "该邀约已超过确认有效期，请联系招聘方重新发送。");
        }

        List<InterviewSlot> slots = readSlots(invitation);
        if (slotIndex == null || slotIndex < 0 || slotIndex >= slots.size()) {
            return InterviewPublicResult.fail("确认失败", "请选择有效的面试时间段。");
        }
        InterviewSlot chosen = slots.get(slotIndex);
        if (chosen.getStart() != null && chosen.getStart().isBefore(now)) {
            return InterviewPublicResult.fail("确认失败", "该时间段已过期，请选择其他时间段。");
        }

        invitation.setConfirmedSlot(slotIndex);
        invitation.setScheduledStart(chosen.getStart());
        invitation.setScheduledEnd(chosen.getEnd());
        invitation.setStatus(InterviewInvitation.STATUS_CONFIRMED);
        invitation.setConfirmedAt(now);
        invitation.setUpdateTime(now);
        invitationMapper.updateById(invitation);

        // 确认后立即创建定时任务：面试开始前 N 分钟正式创建会议并发送提醒
        createOrResetTask(invitation, now);

        logService.record(invitation.getId(), invitation.getUserId(), InterviewOperationLog.ACTION_CONFIRMED,
                "候选人确认面试时间：" + chosen.getLabel() + "，已创建会议提醒任务");
        InterviewPublicResult result = InterviewPublicResult.ok("确认成功",
                "面试时间已确认，会议开始前会再次发送提醒邮件，请留意查收。");
        fillSchedule(result, invitation);
        return result;
    }

    /** 候选人拒绝面试邀约（匿名，幂等） */
    @Transactional(rollbackFor = Exception.class)
    public InterviewPublicResult reject(String token) {
        InterviewInvitation invitation = findByToken(token);
        if (invitation == null) {
            return InterviewPublicResult.fail("操作失败", "邀约链接无效或已被删除。");
        }
        if (InterviewInvitation.STATUS_REJECTED.equals(invitation.getStatus())) {
            return InterviewPublicResult.ok("已拒绝", "您已拒绝本次面试邀约。");
        }
        if (!InterviewInvitation.STATUS_PENDING_CONFIRM.equals(invitation.getStatus())) {
            return InterviewPublicResult.fail("操作失败", statusText(invitation.getStatus()));
        }
        LocalDateTime now = LocalDateTime.now();
        invitation.setStatus(InterviewInvitation.STATUS_REJECTED);
        invitation.setRejectedAt(now);
        invitation.setUpdateTime(now);
        invitationMapper.updateById(invitation);
        logService.record(invitation.getId(), invitation.getUserId(), InterviewOperationLog.ACTION_REJECTED,
                "候选人拒绝了本次面试邀约");
        return InterviewPublicResult.ok("已拒绝", "您已拒绝本次面试邀约，感谢您的反馈。");
    }

    // ==================== 创建与发送 ====================

    /**
     * 创建邀约：预生成 3 个时间段与会议链接 → 落库 → 发送邮件（失败只记录 lastError，不抛出）。
     * <p>
     * 唯一约束 (resume_id, jd_id) 冲突时会抛 {@link DuplicateKeyException}，由调用方决定如何提示。
     */
    private InterviewInvitation createInvitation(Long userId, MatchResult match, Resume resume,
                                                 JobDescription jd, String interviewerEmail) {
        LocalDateTime now = LocalDateTime.now();
        List<InterviewSlot> slots = buildSlots();
        // 邀约阶段即预生成可用会议链接，并关联到本次面试记录
        MeetingProvider.MeetingInfo meeting = meetingProvider.createMeeting(
                "面试：" + jd.getTitle(), slots.get(0).getStart(), slots.get(slots.size() - 1).getEnd());

        InterviewInvitation invitation = new InterviewInvitation();
        invitation.setUserId(userId);
        invitation.setResumeId(resume.getId());
        invitation.setJdId(jd.getId());
        invitation.setMatchId(match.getId());
        invitation.setAgentModelId(resolveAgentModelId(userId));
        invitation.setCandidateName(displayResumeName(resume));
        invitation.setCandidateEmail(resume.getEmail().trim().toLowerCase());
        invitation.setInterviewerEmail(interviewerEmail);
        invitation.setScore(match.getTotalScore() == null ? BigDecimal.ZERO : match.getTotalScore());
        invitation.setStatus(InterviewInvitation.STATUS_PENDING_CONFIRM);
        invitation.setToken(UUID.randomUUID().toString().replace("-", ""));
        invitation.setSlotsJson(writeSlots(slots));
        invitation.setMeetingUrl(meeting.meetingUrl());
        invitation.setMeetingCode(meeting.meetingCode());
        invitation.setJdTitle(jd.getTitle());
        invitation.setCreateTime(now);
        invitation.setUpdateTime(now);
        invitationMapper.insert(invitation);

        logService.record(invitation.getId(), userId, InterviewOperationLog.ACTION_CREATED,
                "Agent 评分 " + invitation.getScore() + " 达到触发条件，自动创建面试邀约；预生成会议链接 "
                        + meeting.meetingUrl());

        try {
            mailService.sendInvitation(invitation, slots);
            updateSent(invitation.getId(), now);
            invitation.setInviteSentAt(now);
            logService.record(invitation.getId(), userId, InterviewOperationLog.ACTION_SENT,
                    "邀约邮件已发送至 " + maskEmail(invitation.getCandidateEmail()));
        } catch (Exception e) {
            String message = truncate("邀约邮件发送失败：" + friendlyMessage(e));
            updateLastError(invitation.getId(), message, now);
            invitation.setLastError(message);
            logService.record(invitation.getId(), userId, InterviewOperationLog.ACTION_FAILED, message);
            log.warn("面试邀约邮件发送失败 invitationId={}, error={}", invitation.getId(), e.getMessage());
        }
        return invitation;
    }

    /** 生成未来 3 天的候选时间段 */
    private List<InterviewSlot> buildSlots() {
        LocalDate base = LocalDate.now().plusDays(1);
        List<InterviewSlot> slots = new ArrayList<>();
        for (int i = 0; i < SLOT_HOURS.length; i++) {
            LocalDateTime start = base.plusDays(i).atTime(SLOT_HOURS[i], 0);
            LocalDateTime end = start.plusHours(1);
            String label = start.format(DATE_FORMAT) + "（" + weekdayText(start.getDayOfWeek()) + "）"
                    + start.format(TIME_FORMAT) + "-" + end.format(TIME_FORMAT);
            slots.add(new InterviewSlot(i, start, end, label));
        }
        return slots;
    }

    /** 创建（或重置）会议提醒任务：执行时间 = 面试开始 - 配置的提前分钟数，已过期则立即执行 */
    private void createOrResetTask(InterviewInvitation invitation, LocalDateTime now) {
        LocalDateTime executeAt = invitation.getScheduledStart()
                .minusMinutes(Math.max(properties.getMeetingAdvanceMinutes(), 0));
        if (executeAt.isBefore(now)) {
            executeAt = now;
        }
        InterviewReminderTask existing = findTaskByInvitation(invitation.getId());
        if (existing == null) {
            InterviewReminderTask task = new InterviewReminderTask();
            task.setInvitationId(invitation.getId());
            task.setUserId(invitation.getUserId());
            task.setStatus(InterviewReminderTask.STATUS_WAITING);
            task.setExecuteAt(executeAt);
            task.setRetryCount(0);
            task.setCreateTime(now);
            task.setUpdateTime(now);
            taskMapper.insert(task);
        } else {
            existing.setStatus(InterviewReminderTask.STATUS_WAITING);
            existing.setExecuteAt(executeAt);
            existing.setRetryCount(0);
            existing.setLastError(null);
            existing.setExecutedAt(null);
            existing.setUpdateTime(now);
            taskMapper.updateById(existing);
        }
    }

    // ==================== 私有辅助 ====================

    private InterviewInvitation findByToken(String token) {
        if (isBlank(token)) {
            return null;
        }
        try {
            return invitationMapper.selectOne(new QueryWrapper<InterviewInvitation>()
                    .eq("token", token.trim()).last("limit 1"));
        } catch (DataAccessException e) {
            log.error("按 token 查询面试邀约失败", e);
            return null;
        }
    }

    private InterviewInvitation findByResumeAndJd(Long resumeId, Long jdId) {
        try {
            return invitationMapper.selectOne(new QueryWrapper<InterviewInvitation>()
                    .eq("resume_id", resumeId).eq("jd_id", jdId).last("limit 1"));
        } catch (DataAccessException e) {
            log.warn("查询已有面试邀约失败 resumeId={}, jdId={}, error={}", resumeId, jdId, e.getMessage());
            return null;
        }
    }

    private InterviewReminderTask findTaskByInvitation(Long invitationId) {
        return taskMapper.selectOne(new QueryWrapper<InterviewReminderTask>()
                .eq("invitation_id", invitationId).last("limit 1"));
    }

    private UserMailbox findDefaultMailbox(Long userId) {
        try {
            return mailboxMapper.selectOne(new QueryWrapper<UserMailbox>()
                    .eq("user_id", userId)
                    .eq("verified", 1)
                    .orderByDesc("is_default")
                    .orderByAsc("id")
                    .last("limit 1"));
        } catch (DataAccessException e) {
            log.warn("查询默认邮箱失败 userId={}, error={}", userId, e.getMessage());
            return null;
        }
    }

    /** 解析用户当前激活的 Agent 模型 id；无可用模型时返回 null，不阻断邀约 */
    private Long resolveAgentModelId(Long userId) {
        try {
            LlmModelConfig model = llmModelService.resolveActiveModelForUser(userId);
            return model == null ? null : model.getId();
        } catch (Exception e) {
            log.debug("解析 Agent 模型失败 userId={}, error={}", userId, e.getMessage());
            return null;
        }
    }

    private void insertTask(InterviewInvitation invitation, LocalDateTime now) {
        InterviewReminderTask task = new InterviewReminderTask();
        task.setInvitationId(invitation.getId());
        task.setUserId(invitation.getUserId());
        task.setStatus(InterviewReminderTask.STATUS_WAITING);
        task.setExecuteAt(now);
        task.setRetryCount(0);
        task.setCreateTime(now);
        task.setUpdateTime(now);
        taskMapper.insert(task);
    }

    private void markExpired(InterviewInvitation invitation) {
        LocalDateTime now = LocalDateTime.now();
        UpdateWrapper<InterviewInvitation> update = new UpdateWrapper<>();
        update.eq("id", invitation.getId())
                .eq("status", InterviewInvitation.STATUS_PENDING_CONFIRM)
                .set("status", InterviewInvitation.STATUS_EXPIRED)
                .set("update_time", now);
        invitationMapper.update(null, update);
        invitation.setStatus(InterviewInvitation.STATUS_EXPIRED);
        logService.record(invitation.getId(), invitation.getUserId(), InterviewOperationLog.ACTION_EXPIRED,
                "确认链接超过有效期，邀约自动过期");
    }

    private void updateSent(Long id, LocalDateTime now) {
        UpdateWrapper<InterviewInvitation> update = new UpdateWrapper<>();
        update.eq("id", id)
                .set("invite_sent_at", now)
                .set("last_error", null)
                .set("update_time", now);
        invitationMapper.update(null, update);
    }

    private void updateLastError(Long id, String message, LocalDateTime now) {
        UpdateWrapper<InterviewInvitation> update = new UpdateWrapper<>();
        update.eq("id", id)
                .set("last_error", message)
                .set("update_time", now);
        invitationMapper.update(null, update);
    }

    private InterviewInvitation requireOwnedInvitation(Long id, Long userId) {
        if (id == null) {
            throw new BusinessException("邀约 id 不能为空");
        }
        InterviewInvitation invitation;
        try {
            invitation = invitationMapper.selectById(id);
        } catch (DataAccessException e) {
            log.error("查询面试邀约失败 id={}", id, e);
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

    /** JSON 序列化候选时间段 */
    private String writeSlots(List<InterviewSlot> slots) {
        try {
            return objectMapper.writeValueAsString(slots);
        } catch (JsonProcessingException e) {
            throw new BusinessException("面试时间段生成失败，请稍后重试");
        }
    }

    /** JSON 反序列化候选时间段（数据损坏时返回空列表，避免整个列表页报错） */
    private List<InterviewSlot> readSlots(InterviewInvitation invitation) {
        if (invitation.getSlotsJson() == null || invitation.getSlotsJson().isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(invitation.getSlotsJson(), new TypeReference<List<InterviewSlot>>() { });
        } catch (Exception e) {
            log.warn("解析面试时间段失败 invitationId={}, error={}", invitation.getId(), e.getMessage());
            return List.of();
        }
    }

    /** 实体转 VO（不含关联名称） */
    private InterviewInvitationVO toVO(InterviewInvitation invitation) {
        InterviewInvitationVO vo = new InterviewInvitationVO();
        vo.setId(invitation.getId());
        vo.setResumeId(invitation.getResumeId());
        vo.setJdId(invitation.getJdId());
        vo.setMatchId(invitation.getMatchId());
        vo.setAgentModelId(invitation.getAgentModelId());
        vo.setCandidateName(invitation.getCandidateName());
        vo.setCandidateEmail(invitation.getCandidateEmail());
        vo.setInterviewerEmail(invitation.getInterviewerEmail());
        vo.setScore(invitation.getScore());
        vo.setStatus(invitation.getStatus());
        vo.setSlots(readSlots(invitation));
        vo.setConfirmedSlot(invitation.getConfirmedSlot());
        vo.setScheduledStart(invitation.getScheduledStart());
        vo.setScheduledEnd(invitation.getScheduledEnd());
        vo.setMeetingUrl(invitation.getMeetingUrl());
        vo.setMeetingCode(invitation.getMeetingCode());
        vo.setMeetingCreatedAt(invitation.getMeetingCreatedAt());
        vo.setInviteSentAt(invitation.getInviteSentAt());
        vo.setConfirmedAt(invitation.getConfirmedAt());
        vo.setRejectedAt(invitation.getRejectedAt());
        vo.setCancelledAt(invitation.getCancelledAt());
        vo.setLastError(invitation.getLastError());
        vo.setCreateTime(invitation.getCreateTime());
        vo.setUpdateTime(invitation.getUpdateTime());
        vo.setJdTitle(invitation.getJdTitle());
        return vo;
    }

    /** 批量补齐简历姓名与岗位名称 */
    private void enrich(List<InterviewInvitationVO> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        List<Long> resumeIds = records.stream().map(InterviewInvitationVO::getResumeId)
                .filter(java.util.Objects::nonNull).distinct().collect(Collectors.toList());
        List<Long> jdIds = records.stream().map(InterviewInvitationVO::getJdId)
                .filter(java.util.Objects::nonNull).distinct().collect(Collectors.toList());
        Map<Long, String> resumeNames = new HashMap<>();
        Map<Long, String> jdTitles = new HashMap<>();
        try {
            if (!resumeIds.isEmpty()) {
                for (Resume resume : resumeMapper.selectBatchIds(resumeIds)) {
                    resumeNames.put(resume.getId(), displayResumeName(resume));
                }
            }
            if (!jdIds.isEmpty()) {
                for (JobDescription jd : jobMapper.selectBatchIds(jdIds)) {
                    jdTitles.put(jd.getId(), jd.getTitle());
                }
            }
        } catch (DataAccessException e) {
            log.warn("补齐面试邀约关联信息失败: {}", e.getMessage());
        }
        for (InterviewInvitationVO vo : records) {
            vo.setResumeName(resumeNames.getOrDefault(vo.getResumeId(), "简历#" + vo.getResumeId()));
            vo.setJdTitle(jdTitles.getOrDefault(vo.getJdId(), vo.getJdTitle() == null ? "岗位#" + vo.getJdId() : vo.getJdTitle()));
        }
    }

    private void fillSchedule(InterviewPublicResult result, InterviewInvitation invitation) {
        result.setScheduledStart(invitation.getScheduledStart());
        result.setScheduledEnd(invitation.getScheduledEnd());
        result.setMeetingUrl(invitation.getMeetingUrl());
    }

    private String statusText(String status) {
        if (status == null) {
            return "邀约状态异常，请联系招聘方。";
        }
        return switch (status) {
            case InterviewInvitation.STATUS_REJECTED -> "该邀约已被拒绝。";
            case InterviewInvitation.STATUS_EXPIRED -> "该邀约已过期，请联系招聘方重新发送。";
            case InterviewInvitation.STATUS_CANCELLED -> "该邀约已被招聘方取消。";
            case InterviewInvitation.STATUS_FAILED -> "该邀约处理失败，请联系招聘方。";
            default -> "该邀约当前状态为 " + status + "，无法执行该操作。";
        };
    }

    private String displayResumeName(Resume resume) {
        if (resume.getName() != null && !resume.getName().isBlank()) {
            return resume.getName();
        }
        return resume.getFileName() == null ? "未命名简历" : resume.getFileName();
    }

    private String weekdayText(DayOfWeek dayOfWeek) {
        return switch (dayOfWeek) {
            case MONDAY -> "周一";
            case TUESDAY -> "周二";
            case WEDNESDAY -> "周三";
            case THURSDAY -> "周四";
            case FRIDAY -> "周五";
            case SATURDAY -> "周六";
            case SUNDAY -> "周日";
        };
    }

    private String friendlyMessage(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }

    private String nvl(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= MAX_ERROR_LENGTH ? value : value.substring(0, MAX_ERROR_LENGTH);
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** 日志脱敏：ab***@example.com */
    private String maskEmail(String email) {
        if (email == null || !email.contains("@")) return "***";
        int at = email.indexOf('@');
        String name = email.substring(0, at);
        String domain = email.substring(at);
        if (name.length() <= 2) return "***" + domain;
        return name.substring(0, 2) + "***" + domain;
    }
}
