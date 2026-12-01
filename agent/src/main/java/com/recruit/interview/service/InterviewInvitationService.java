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
import com.recruit.interview.ai.service.AiInterviewService;
import com.recruit.interview.config.InterviewProperties;
import com.recruit.interview.dto.InterviewDuplicateVO;
import com.recruit.interview.dto.InterviewInvitationVO;
import com.recruit.interview.dto.InterviewInviteRequest;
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
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * AI 面试邀约核心服务。
 * <p>
 * 全流程：
 * <ol>
 *   <li><b>自动触发</b>：简历-岗位匹配结果落库后调用 {@link #tryAutoInvite}，
 *       综合评分 ≥ 用户设置的阈值（默认 85）时自动创建邀约；同一简历+岗位只创建一次；</li>
 *   <li><b>发送邀约</b>：读取招聘方默认邮箱作为面试官邮箱，向简历邮箱发送含 1-5 个可选时间段、
 *       确认/拒绝链接，以及视频会议链接或现场地点的 HTML 邮件；</li>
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
    private final AiInterviewService aiInterviewService;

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
                                      ObjectMapper objectMapper,
                                      AiInterviewService aiInterviewService) {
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
        this.aiInterviewService = aiInterviewService;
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
            LocalDateTime now = LocalDateTime.now();
            InterviewInvitation invitation = createInvitation(userId, match, resume, jd, mailbox.getEmail(),
                    buildSlots(), InterviewInvitation.MODE_ONLINE, null, null,
                    now.plusHours(Math.max(properties.getConfirmTokenTtlHours(), 1)));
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

    /** 手动发起邀约（按匹配结果 id）：兼容旧调用，内部转成统一请求。 */
    public InterviewInvitationVO inviteByMatch(Long matchId) {
        InterviewInviteRequest request = new InterviewInviteRequest();
        request.setMatchId(matchId);
        return invite(request);
    }

    /**
     * 手动发起邀约（真实业务主入口）。
     * <p>
     * 支持两种对象选择方式：按匹配结果（matchId）或按「简历 + 岗位」直接选择；
     * 支持自定义候选时间段、线上面试/现场面试、地点与补充说明。
     * 所有校验都在落库前完成：归属、邮箱、默认邮箱、重复邀约、时间段合法性。
     */
    public InterviewInvitationVO invite(InterviewInviteRequest request) {
        Long userId = currentUserId();
        if (request == null) {
            throw new BusinessException("请选择邀约对象");
        }
        MatchResult match = resolveMatch(userId, request);
        Long resumeId = match == null ? request.getResumeId() : match.getResumeId();
        Long jdId = match == null ? request.getJdId() : match.getJdId();
        if (resumeId == null || jdId == null) {
            throw new BusinessException("请选择岗位与候选人");
        }
        Resume resume = resumeMapper.selectById(resumeId);
        if (resume == null || !userId.equals(resume.getUserId())) {
            throw new BusinessException("简历不存在或无权访问");
        }
        JobDescription jd = jobMapper.selectById(jdId);
        if (jd == null || !userId.equals(jd.getUserId())) {
            throw new BusinessException("岗位不存在或无权访问");
        }
        if (isBlank(resume.getEmail())) {
            throw new BusinessException("候选人简历未识别到邮箱，无法发送面试邀约");
        }
        if (!mailService.isConfigured()) {
            log.warn("邮件服务未配置，将以开发模式创建邀约（不实际发送邮件）resumeId={}", resume.getId());
        }
        UserMailbox mailbox = findDefaultMailbox(userId);
        if (mailbox == null && mailService.isConfigured()) {
            throw new BusinessException("请先绑定默认邮箱，用于接收面试提醒");
        }
        String interviewerEmail = mailbox != null ? mailbox.getEmail() : mailService.defaultMailboxEmail();
        if (findByResumeAndJd(resume.getId(), jd.getId()) != null) {
            throw new BusinessException("该候选人已存在该岗位的面试邀约，请勿重复发送");
        }

        List<InterviewSlot> slots = normalizeSlots(request.getSlots());
        String mode = normalizeMode(request.getInterviewMode());
        String location = normalizeLocation(mode, request.getLocation());
        String note = normalizeNote(request.getNote());
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expireAt = now.plusHours(Math.max(properties.getConfirmTokenTtlHours(), 1));

        InterviewInvitation invitation;
        try {
            invitation = createInvitation(userId, match, resume, jd, interviewerEmail,
                    slots, mode, location, note, expireAt);
        } catch (DuplicateKeyException e) {
            throw new BusinessException("该候选人已存在该岗位的面试邀约，请勿重复发送");
        }
        if (invitation.getInviteSentAt() == null) {
            throw new BusinessException("邀约已创建，但邮件发送失败：" + nvl(invitation.getLastError(), "请稍后重试"));
        }
        return toVO(invitation);
    }

    /** 查询当前用户是否已存在「简历 + 岗位」的邀约（前端选择对象后即时预校验） */
    public InterviewDuplicateVO check(Long resumeId, Long jdId) {
        Long userId = currentUserId();
        if (resumeId == null || jdId == null) {
            return new InterviewDuplicateVO(false, null, null);
        }
        InterviewInvitation existing = findByResumeAndJd(resumeId, jdId);
        if (existing == null || !userId.equals(existing.getUserId())) {
            return new InterviewDuplicateVO(false, null, null);
        }
        return new InterviewDuplicateVO(true, existing.getId(), existing.getStatus());
    }

    /** 按状态统计当前用户邀约数量（看板卡片，缺失状态补 0） */
    public Map<String, Long> stats() {
        Long userId = currentUserId();
        Map<String, Long> result = new LinkedHashMap<>();
        for (String status : List.of(InterviewInvitation.STATUS_PENDING_CONFIRM,
                InterviewInvitation.STATUS_CONFIRMED, InterviewInvitation.STATUS_MEETING_CREATED,
                InterviewInvitation.STATUS_REJECTED, InterviewInvitation.STATUS_EXPIRED,
                InterviewInvitation.STATUS_CANCELLED, InterviewInvitation.STATUS_FAILED)) {
            result.put(status, 0L);
        }
        long total = 0L;
        try {
            QueryWrapper<InterviewInvitation> wrapper = new QueryWrapper<>();
            wrapper.select("status", "COUNT(*) AS cnt")
                    .eq("user_id", userId)
                    .groupBy("status");
            List<Map<String, Object>> rows = invitationMapper.selectMaps(wrapper);
            for (Map<String, Object> row : rows) {
                if (row == null) {
                    continue;
                }
                Object statusValue = row.get("status");
                Object countValue = row.get("cnt");
                if (statusValue == null || !(countValue instanceof Number number)) {
                    continue;
                }
                long count = number.longValue();
                result.put(String.valueOf(statusValue), count);
                total += count;
            }
        } catch (Exception e) {
            // 统计属于看板增强能力，失败时返回 0 不影响列表主流程
            log.warn("统计面试邀约失败 userId={}, error={}", userId, e.getMessage());
        }
        result.put("TOTAL", total);
        return result;
    }

    // ==================== 查询 ====================

    /** 兼容旧调用（Agent 只读工具）：不带关键词的分页查询 */
    public PageResult<InterviewInvitationVO> list(String status, int page, int size) {
        return list(status, null, page, size);
    }

    /** 分页查询当前用户的邀约（可按状态、候选人姓名/邮箱过滤，按创建时间倒序） */
    public PageResult<InterviewInvitationVO> list(String status, String keyword, int page, int size) {
        Long userId = currentUserId();
        int pageNo = Math.max(page, 1);
        int pageSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);

        QueryWrapper<InterviewInvitation> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId);
        if (!isBlank(status)) {
            wrapper.eq("status", status);
        }
        if (!isBlank(keyword)) {
            String like = keyword.trim();
            if (like.length() > 64) {
                like = like.substring(0, 64);
            }
            String finalLike = like;
            wrapper.and(w -> w.like("candidate_name", finalLike).or().like("candidate_email", finalLike));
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

    /**
     * 重新发送 / 重新发起邀约。
     * <p>
     * 待确认：保留原时间段与令牌，仅顺延确认截止时间并重发邮件；
     * 已过期 / 已拒绝 / 已取消：重置为待确认，重新生成时间段与令牌（旧邮件链接立即失效），
     * 线上邀约缺失会议链接时一并补建，然后重发邮件。
     */
    @Transactional(rollbackFor = Exception.class)
    public InterviewInvitationVO resend(Long id) {
        return resend(id, null);
    }

    /**
     * 重新发送 / 重新发起邀约（可自定义新的候选时间段）。
     * <p>
     * 重新邀约时优先使用请求里的时间段；未传时回退系统默认时间段。
     */
    @Transactional(rollbackFor = Exception.class)
    public InterviewInvitationVO resend(Long id, InterviewInviteRequest request) {
        InterviewInvitation invitation = requireOwnedInvitation(id, currentUserId());
        String status = invitation.getStatus();
        boolean reinvite = InterviewInvitation.STATUS_EXPIRED.equals(status)
                || InterviewInvitation.STATUS_REJECTED.equals(status)
                || InterviewInvitation.STATUS_CANCELLED.equals(status);
        if (!InterviewInvitation.STATUS_PENDING_CONFIRM.equals(status) && !reinvite) {
            if (InterviewInvitation.STATUS_FAILED.equals(status)) {
                throw new BusinessException("失败的邀约请使用「重试」操作");
            }
            throw new BusinessException("当前状态不支持重新发送或重新邀约");
        }

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expireAt = now.plusHours(Math.max(properties.getConfirmTokenTtlHours(), 1));
        List<InterviewSlot> slots;
        if (reinvite && request != null && request.getSlots() != null && !request.getSlots().isEmpty()) {
            // 重新邀约时允许招聘方重新选择时间段
            slots = normalizeSlots(request.getSlots());
        } else if (reinvite) {
            slots = buildSlots();
        } else {
            slots = readSlots(invitation);
        }
        if (slots.isEmpty()) {
            // 时间段数据损坏时重新生成，保证邮件里始终有可选项
            slots = buildSlots();
        }
        String newToken = reinvite ? UUID.randomUUID().toString().replace("-", "") : invitation.getToken();
        MeetingProvider.MeetingInfo meeting = null;
        if (reinvite && InterviewInvitation.MODE_ONLINE.equals(effectiveMode(invitation))) {
            // 重新邀约时时间段已变化，会议链接按新时间段重新生成
            meeting = meetingProvider.createMeeting("面试：" + nvl(invitation.getJdTitle(), "招聘岗位"),
                    slots.get(0).getStart(), slots.get(slots.size() - 1).getEnd());
        }

        UpdateWrapper<InterviewInvitation> update = new UpdateWrapper<>();
        update.eq("id", id)
                .set("expire_at", expireAt)
                .set("last_error", null)
                .set("update_time", now);
        if (reinvite) {
            update.set("status", InterviewInvitation.STATUS_PENDING_CONFIRM)
                    .set("token", newToken)
                    .set("slots_json", writeSlots(slots))
                    .set("confirmed_slot", null)
                    .set("scheduled_start", null)
                    .set("scheduled_end", null)
                    .set("confirmed_at", null)
                    .set("rejected_at", null)
                    .set("cancelled_at", null)
                    .set("meeting_created_at", null)
                    .set("invite_sent_at", null);
            if (meeting != null) {
                update.set("meeting_url", meeting.meetingUrl()).set("meeting_code", meeting.meetingCode());
            }
        } else {
            update.set("slots_json", writeSlots(slots));
        }
        invitationMapper.update(null, update);

        // 本地对象同步，保证邮件模板与返回 VO 使用最新值
        invitation.setExpireAt(expireAt);
        invitation.setLastError(null);
        invitation.setUpdateTime(now);
        invitation.setSlotsJson(writeSlots(slots));
        if (reinvite) {
            invitation.setStatus(InterviewInvitation.STATUS_PENDING_CONFIRM);
            invitation.setToken(newToken);
            invitation.setConfirmedSlot(null);
            invitation.setScheduledStart(null);
            invitation.setScheduledEnd(null);
            invitation.setConfirmedAt(null);
            invitation.setRejectedAt(null);
            invitation.setCancelledAt(null);
            invitation.setMeetingCreatedAt(null);
            invitation.setInviteSentAt(null);
            if (meeting != null) {
                invitation.setMeetingUrl(meeting.meetingUrl());
                invitation.setMeetingCode(meeting.meetingCode());
            }
            // 历史提醒任务同步取消，避免旧邀约的提醒继续发送
            UpdateWrapper<InterviewReminderTask> taskUpdate = new UpdateWrapper<>();
            taskUpdate.eq("invitation_id", id)
                    .in("status", InterviewReminderTask.STATUS_WAITING, InterviewReminderTask.STATUS_RUNNING)
                    .set("status", InterviewReminderTask.STATUS_CANCELLED)
                    .set("executed_at", now)
                    .set("update_time", now);
            taskMapper.update(null, taskUpdate);
        }

        fillJdTitle(invitation);
        // 邀约/重新邀约邮件统一附带候选人 AI 面试链接；生成失败时降级为不附带，不影响邮件发送
        String aiInterviewUrl = aiInterviewService.ensureRoomUrlForInvitation(invitation);
        try {
            mailService.sendInvitation(invitation, slots, aiInterviewUrl);
        } catch (Exception e) {
            String message = truncate("邀约邮件发送失败：" + friendlyMessage(e));
            updateLastError(id, message, now);
            logService.record(id, invitation.getUserId(), InterviewOperationLog.ACTION_FAILED, message);
            throw new BusinessException(message);
        }
        updateSent(id, now);
        invitation.setInviteSentAt(now);
        if (mailService.isConfigured()) {
            invitation.setLastError(null);
            logService.record(id, invitation.getUserId(), InterviewOperationLog.ACTION_RESENT,
                    (reinvite ? "已重新发起邀约" : "邀约邮件已重新发送")
                            + "至 " + maskEmail(invitation.getCandidateEmail()));
        } else {
            String note = "开发模式：SMTP 未配置，邮件未实际发送；配置后可使用重发";
            updateLastError(id, note, now);
            invitation.setLastError(note);
            logService.record(id, invitation.getUserId(), InterviewOperationLog.ACTION_RESENT,
                    "开发模式：未实际发送邮件（" + maskEmail(invitation.getCandidateEmail()) + "）");
        }
        return toVO(invitation);
    }

    /** 取消邀约（待确认 / 已确认可取消） */
    @Transactional(rollbackFor = Exception.class)
    public InterviewInvitationVO cancel(Long id) {
        InterviewInvitation invitation = requireOwnedInvitation(id, currentUserId());
        if (!InterviewInvitation.STATUS_PENDING_CONFIRM.equals(invitation.getStatus())
                && !InterviewInvitation.STATUS_CONFIRMED.equals(invitation.getStatus())
                && !InterviewInvitation.STATUS_MEETING_CREATED.equals(invitation.getStatus())) {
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
        LocalDateTime expireAt = effectiveExpireAt(invitation);
        if (expireAt != null && expireAt.isBefore(now)) {
            markExpired(invitation);
            return InterviewPublicResult.fail("邀约已过期", "该邀约已超过确认有效期，请联系招聘方重新发送。");
        }

        if (aiInterviewService.hasIncompleteWrittenTest(invitation.getId())) {
            return InterviewPublicResult.fail("请先完成笔试", "请先完成笔试，完成后即可确认面试时间。");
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

        // 日程同步：确认成功后立即补发一封带 .ics 日历附件的邮件；失败只告警，绝不影响确认结果
        sendConfirmedMailQuietly(invitation);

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
     * 创建邀约：写入时间段、面试方式/地点/说明 → 落库 → 发送邮件（失败只记录 lastError，不抛出）。
     * <p>
     * 唯一约束 (resume_id, jd_id) 冲突时会抛 {@link DuplicateKeyException}，由调用方决定如何提示。
     */
    private InterviewInvitation createInvitation(Long userId, MatchResult match, Resume resume,
                                                 JobDescription jd, String interviewerEmail,
                                                 List<InterviewSlot> slots, String mode, String location,
                                                 String note, LocalDateTime expireAt) {
        LocalDateTime now = LocalDateTime.now();
        // 仅线上面试预生成会议链接；现场面试使用 location
        MeetingProvider.MeetingInfo meeting = null;
        if (InterviewInvitation.MODE_ONLINE.equals(mode)) {
            meeting = meetingProvider.createMeeting(
                    "面试：" + jd.getTitle(), slots.get(0).getStart(), slots.get(slots.size() - 1).getEnd());
        }

        InterviewInvitation invitation = new InterviewInvitation();
        invitation.setUserId(userId);
        invitation.setResumeId(resume.getId());
        invitation.setJdId(jd.getId());
        invitation.setMatchId(match == null ? null : match.getId());
        invitation.setAgentModelId(resolveAgentModelId(userId));
        invitation.setCandidateName(displayResumeName(resume));
        invitation.setCandidateEmail(resume.getEmail().trim().toLowerCase());
        invitation.setInterviewerEmail(interviewerEmail);
        invitation.setInterviewMode(mode);
        invitation.setLocation(location);
        invitation.setNote(note);
        invitation.setExpireAt(expireAt);
        invitation.setScore(match == null || match.getTotalScore() == null ? BigDecimal.ZERO : match.getTotalScore());
        invitation.setStatus(InterviewInvitation.STATUS_PENDING_CONFIRM);
        invitation.setToken(UUID.randomUUID().toString().replace("-", ""));
        invitation.setSlotsJson(writeSlots(slots));
        if (meeting != null) {
            invitation.setMeetingUrl(meeting.meetingUrl());
            invitation.setMeetingCode(meeting.meetingCode());
        }
        invitation.setJdTitle(jd.getTitle());
        invitation.setCreateTime(now);
        invitation.setUpdateTime(now);
        invitationMapper.insert(invitation);

        logService.record(invitation.getId(), userId, InterviewOperationLog.ACTION_CREATED,
                "创建面试邀约（评分 " + invitation.getScore() + "）："
                        + (InterviewInvitation.MODE_ONSITE.equals(mode) ? "现场面试" : "视频面试")
                        + "；候选时间段 " + slots.size() + " 个"
                        + (meeting == null ? "" : "；预生成会议链接 " + meeting.meetingUrl()));

        try {
            // 邀约邮件自动附带 AI 面试链接（场次在此自动创建）；生成失败时传 null，不阻断邀约发送
            String aiInterviewUrl = aiInterviewService.ensureRoomUrlForInvitation(invitation);
            mailService.sendInvitation(invitation, slots, aiInterviewUrl);
            updateSent(invitation.getId(), now);
            invitation.setInviteSentAt(now);
            if (mailService.isConfigured()) {
                logService.record(invitation.getId(), userId, InterviewOperationLog.ACTION_SENT,
                        "邀约邮件已发送至 " + maskEmail(invitation.getCandidateEmail()));
            } else {
                String devNote = "开发模式：SMTP 未配置，邮件未实际发送；配置后可使用重发";
                updateLastError(invitation.getId(), devNote, now);
                invitation.setLastError(devNote);
                logService.record(invitation.getId(), userId, InterviewOperationLog.ACTION_SENT,
                        "开发模式：已创建邀约，未实际发送邮件");
            }
        } catch (Exception e) {
            String message = truncate("邀约邮件发送失败：" + friendlyMessage(e));
            updateLastError(invitation.getId(), message, now);
            invitation.setLastError(message);
            logService.record(invitation.getId(), userId, InterviewOperationLog.ACTION_FAILED, message);
            log.warn("面试邀约邮件发送失败 invitationId={}, error={}", invitation.getId(), e.getMessage());
        }
        return invitation;
    }

    /** 生成未来 3 天的默认候选时间段（未自定义时使用） */
    private List<InterviewSlot> buildSlots() {
        LocalDate base = LocalDate.now().plusDays(1);
        List<InterviewSlot> slots = new ArrayList<>();
        for (int i = 0; i < SLOT_HOURS.length; i++) {
            LocalDateTime start = base.plusDays(i).atTime(SLOT_HOURS[i], 0);
            LocalDateTime end = start.plusHours(1);
            slots.add(new InterviewSlot(i, start, end, formatSlotLabel(start, end)));
        }
        return slots;
    }

    /** 统一时间段展示文案：2026-12-03（周四）14:00-15:00 */
    private String formatSlotLabel(LocalDateTime start, LocalDateTime end) {
        return start.format(DATE_FORMAT) + "（" + weekdayText(start.getDayOfWeek()) + "）"
                + start.format(TIME_FORMAT) + "-" + end.format(TIME_FORMAT);
    }

    /** 校验并标准化用户自定义时间段：最多 5 个、结束晚于开始、开始晚于当前时间、不允许重复 */
    private List<InterviewSlot> normalizeSlots(List<InterviewInviteRequest.SlotRequest> requested) {
        if (requested == null || requested.isEmpty()) {
            return buildSlots();
        }
        if (requested.size() > 5) {
            throw new BusinessException("最多配置 5 个候选时间段");
        }
        LocalDateTime now = LocalDateTime.now();
        List<InterviewSlot> slots = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (InterviewInviteRequest.SlotRequest item : requested) {
            if (item == null || item.getStart() == null || item.getEnd() == null) {
                throw new BusinessException("请完整填写每个时间段的开始与结束时间");
            }
            if (!item.getEnd().isAfter(item.getStart())) {
                throw new BusinessException("时间段的结束时间必须晚于开始时间");
            }
            if (item.getStart().isBefore(now)) {
                throw new BusinessException("面试时间段必须晚于当前时间");
            }
            if (!seen.add(item.getStart().toString())) {
                throw new BusinessException("存在重复的面试开始时间");
            }
            slots.add(new InterviewSlot(0, item.getStart(), item.getEnd(), ""));
        }
        slots.sort(Comparator.comparing(InterviewSlot::getStart));
        for (int i = 0; i < slots.size(); i++) {
            InterviewSlot slot = slots.get(i);
            slot.setSlotId(i);
            slot.setLabel(formatSlotLabel(slot.getStart(), slot.getEnd()));
        }
        return slots;
    }

    /** 面试方式标准化：空=ONLINE，只允许 ONLINE / ONSITE */
    private String normalizeMode(String mode) {
        if (isBlank(mode)) {
            return InterviewInvitation.MODE_ONLINE;
        }
        String normalized = mode.trim().toUpperCase(Locale.ROOT);
        if (!InterviewInvitation.MODE_ONLINE.equals(normalized)
                && !InterviewInvitation.MODE_ONSITE.equals(normalized)) {
            throw new BusinessException("面试方式仅支持 ONLINE（视频）或 ONSITE（现场）");
        }
        return normalized;
    }

    /** 现场面试必须填写地点；线上面试忽略地点 */
    private String normalizeLocation(String mode, String location) {
        if (!InterviewInvitation.MODE_ONSITE.equals(mode)) {
            return null;
        }
        if (isBlank(location)) {
            throw new BusinessException("现场面试请填写面试地点");
        }
        String trimmed = location.trim();
        if (trimmed.length() > 200) {
            throw new BusinessException("面试地点不能超过 200 个字符");
        }
        return trimmed;
    }

    /** 补充说明：可选，最长 500 字 */
    private String normalizeNote(String note) {
        if (isBlank(note)) {
            return null;
        }
        String trimmed = note.trim();
        if (trimmed.length() > 500) {
            throw new BusinessException("补充说明不能超过 500 个字符");
        }
        return trimmed;
    }

    /** 解析请求中的匹配结果：优先 matchId；否则按简历 + 岗位反查（不存在返回 null，评分按 0 处理） */
    private MatchResult resolveMatch(Long userId, InterviewInviteRequest request) {
        if (request.getMatchId() != null) {
            MatchResult match = matchMapper.selectById(request.getMatchId());
            if (match == null) {
                throw new BusinessException("匹配结果不存在");
            }
            if (!userId.equals(match.getUserId())) {
                throw new BusinessException(403, "无权访问该匹配结果");
            }
            return match;
        }
        if (request.getResumeId() == null || request.getJdId() == null) {
            return null;
        }
        try {
            return matchMapper.selectOne(new QueryWrapper<MatchResult>()
                    .eq("user_id", userId)
                    .eq("resume_id", request.getResumeId())
                    .eq("jd_id", request.getJdId())
                    .last("limit 1"));
        } catch (DataAccessException e) {
            log.warn("查询匹配结果失败 resumeId={}, jdId={}, error={}",
                    request.getResumeId(), request.getJdId(), e.getMessage());
            return null;
        }
    }

    /** 补充岗位名称（jdTitle 为非 DB 字段，发邮件前按需回查一次） */
    private void fillJdTitle(InterviewInvitation invitation) {
        if (!isBlank(invitation.getJdTitle()) || invitation.getJdId() == null) {
            return;
        }
        JobDescription jd = jobMapper.selectById(invitation.getJdId());
        if (jd != null) {
            invitation.setJdTitle(jd.getTitle());
        }
    }

    /** 历史数据 interview_mode 为空时按线上面试处理 */
    private String effectiveMode(InterviewInvitation invitation) {
        return isBlank(invitation.getInterviewMode())
                ? InterviewInvitation.MODE_ONLINE : invitation.getInterviewMode();
    }

    /** 确认截止时间：优先 expire_at，历史数据回退 create_time + TTL */
    private LocalDateTime effectiveExpireAt(InterviewInvitation invitation) {
        if (invitation.getExpireAt() != null) {
            return invitation.getExpireAt();
        }
        if (invitation.getCreateTime() == null) {
            return null;
        }
        return invitation.getCreateTime().plusHours(Math.max(properties.getConfirmTokenTtlHours(), 1));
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

    /**
     * 补发带日历附件的确认邮件（best-effort）。
     * <p>
     * 邮件服务未配置、SMTP 异常、模板异常等任何问题都只记录日志，不向候选人暴露错误，
     * 也不回滚已写入的确认状态与定时任务。
     */
    private void sendConfirmedMailQuietly(InterviewInvitation invitation) {
        try {
            if (!mailService.isConfigured()) {
                log.warn("面试确认邮件跳过：邮件服务未配置 invitationId={}", invitation.getId());
                return;
            }
            fillJdTitle(invitation);
            mailService.sendConfirmed(invitation);
            log.info("面试确认邮件已发送（含日历附件） invitationId={}", invitation.getId());
        } catch (Exception e) {
            log.warn("面试确认邮件发送失败 invitationId={}, error={}", invitation.getId(), e.getMessage());
        }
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
        vo.setInterviewMode(effectiveMode(invitation));
        vo.setLocation(invitation.getLocation());
        vo.setNote(invitation.getNote());
        vo.setExpireAt(effectiveExpireAt(invitation));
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
        result.setInterviewMode(effectiveMode(invitation));
        if (InterviewInvitation.MODE_ONSITE.equals(effectiveMode(invitation))) {
            result.setLocation(invitation.getLocation());
        } else {
            result.setMeetingUrl(invitation.getMeetingUrl());
        }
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
