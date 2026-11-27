package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.app.event.ApprovalRequestedEvent;
import com.recruit.common.api.PageResult;
import com.recruit.common.crypto.AesCipher;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.common.security.LoginUser;
import com.recruit.common.security.SecurityUtils;
import com.recruit.common.util.IdGen;
import com.recruit.common.util.MaskUtil;
import com.recruit.domain.dto.BatchDtos;
import com.recruit.domain.dto.InvitationDtos;
import com.recruit.domain.entity.Blacklist;
import com.recruit.domain.entity.Candidate;
import com.recruit.domain.entity.Invitation;
import com.recruit.domain.entity.InvitationTemplate;
import com.recruit.domain.entity.Job;
import com.recruit.domain.entity.MailAccount;
import com.recruit.domain.entity.MailMessage;
import com.recruit.domain.entity.MatchRecord;
import com.recruit.domain.entity.Resume;
import com.recruit.domain.enums.InvitationStatus;
import com.recruit.infra.mail.MailGateway;
import com.recruit.infra.calendar.CalendarProvider;
import com.recruit.infra.mapper.BlacklistMapper;
import com.recruit.infra.mapper.CandidateMapper;
import com.recruit.infra.mapper.InvitationMapper;
import com.recruit.infra.mapper.InvitationTemplateMapper;
import com.recruit.infra.mapper.JobMapper;
import com.recruit.infra.mapper.MailAccountMapper;
import com.recruit.infra.mapper.MailMessageMapper;
import com.recruit.infra.mapper.ResumeMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 邀约全流程：草稿 → 审批 → 发送 → 重试/退订，含 7 天重复拦截与审批人互斥。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InvitationService {

    private static final DateTimeFormatter DISPLAY_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter ICS_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
    private static final int MAX_RETRY = 3;

    private final InvitationMapper invitationMapper;
    private final InvitationTemplateMapper templateMapper;
    private final BlacklistMapper blacklistMapper;
    private final CandidateMapper candidateMapper;
    private final JobMapper jobMapper;
    private final ResumeMapper resumeMapper;
    private final MailMessageMapper mailMessageMapper;
    private final MailAccountMapper mailAccountMapper;
    private final MailGateway mailGateway;
    private final AesCipher aesCipher;
    private final MatchService matchService;
    private final ConfigService configService;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;
    private final MailOAuthService mailOAuthService;
    private final RecruitMetrics recruitMetrics;
    private final CalendarProvider calendarProvider;
    private final DataScopeService dataScopeService;

    @Transactional
    public InvitationDtos.InvitationVO draft(InvitationDtos.DraftRequest request) {
        LoginUser user = SecurityUtils.requireUser();
        MatchRecord match = matchService.requireMatch(request.matchId());
        Candidate candidate = candidateMapper.selectById(match.getCandidateId());
        if (candidate == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "候选人不存在");
        }
        Job job = jobMapper.selectById(match.getJobId());
        if (job == null) {
            throw new BizException(ErrorCode.RECRUIT_JOB_NOT_FOUND);
        }

        int windowDays = configService.getInt("invite.duplicate.window.days", 7);
        Long duplicated = invitationMapper.selectCount(new LambdaQueryWrapper<Invitation>()
                .eq(Invitation::getCandidateId, candidate.getId())
                .eq(Invitation::getJobId, job.getId())
                .eq(Invitation::getDelFlag, "0")
                .in(Invitation::getStatus, List.of("DRAFT", "PENDING_APPROVAL", "APPROVED",
                        "SENDING", "SENT", "REPLIED"))
                .ge(Invitation::getCreateTime, LocalDateTime.now().minusDays(windowDays)));
        if (duplicated != null && duplicated > 0) {
            throw new BizException(ErrorCode.RECRUIT_INVITE_DUPLICATE,
                    "同一候选人与岗位 " + windowDays + " 天内已存在邀约");
        }

        String toEmail = resolveEmail(candidate, match);
        if (!StringUtils.hasText(toEmail)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "候选人缺少可用的收件邮箱，请先在简历中补全");
        }
        ensureNotBlacklisted(toEmail);

        InvitationTemplate template = resolveTemplate(request.templateId());
        LocalDateTime interviewTime = parseTime(request.interviewTime());
        String mode = StringUtils.hasText(request.interviewMode()) ? request.interviewMode() : "VIDEO";
        String location = request.location() == null ? "" : request.location();
        String interviewer = request.interviewer() == null ? "" : request.interviewer();

        Map<String, String> variables = variables(candidate, job, interviewTime, mode, location, interviewer);
        String subject = render(template.getSubjectTpl(), variables);
        String body = render(template.getBodyTpl(), variables);

        Invitation invitation = new Invitation();
        invitation.setMatchId(match.getId());
        invitation.setCandidateId(candidate.getId());
        invitation.setJobId(job.getId());
        invitation.setAccountId(resolveAccount(user).getId());
        invitation.setTemplateId(template.getId());
        invitation.setToEmail(toEmail);
        invitation.setSubject(subject);
        invitation.setBodySnapshot(body);
        invitation.setInterviewTime(interviewTime);
        invitation.setTimezone("Asia/Shanghai");
        invitation.setInterviewMode(mode);
        invitation.setLocation(location);
        invitation.setInterviewer(interviewer);
        invitation.setStatus(InvitationStatus.DRAFT.name());
        invitation.setRetryCount(0);
        invitation.setVersion(0);
        invitation.setIcsContent(buildIcs(subject, body, interviewTime, location, toEmail, 0L));
        invitation.setUnsubscribeToken(IdGen.token());
        invitation.setConfirmToken(IdGen.token());
        invitation.setCreateBy(user.getUserId());
        invitation.setUpdateBy(user.getUserId());
        invitation.setCreateTime(LocalDateTime.now());
        invitation.setDelFlag("0");
        invitationMapper.insert(invitation);

        auditService.record("INVITATION", "DRAFT", "INVITATION", String.valueOf(invitation.getId()),
                "SUCCESS", Map.of("matchId", match.getId()), null);
        return toVo(invitation);
    }

    @Transactional
    public InvitationDtos.InvitationVO updateDraft(Long id, InvitationDtos.DraftUpdateRequest request) {
        Invitation invitation = requireInvitation(id);
        if (!InvitationStatus.DRAFT.name().equals(invitation.getStatus())) {
            throw new BizException(ErrorCode.RECRUIT_INVITATION_STATUS_INVALID);
        }
        if (StringUtils.hasText(request.interviewTime())) {
            invitation.setInterviewTime(parseTime(request.interviewTime()));
        }
        if (StringUtils.hasText(request.interviewMode())) {
            invitation.setInterviewMode(request.interviewMode());
        }
        if (request.location() != null) {
            invitation.setLocation(request.location());
        }
        if (request.interviewer() != null) {
            invitation.setInterviewer(request.interviewer());
        }
        if (StringUtils.hasText(request.subject())) {
            invitation.setSubject(request.subject());
        }
        if (StringUtils.hasText(request.body())) {
            invitation.setBodySnapshot(request.body());
        }
        invitation.setIcsContent(buildIcs(invitation.getSubject(), invitation.getBodySnapshot(),
                invitation.getInterviewTime(), invitation.getLocation(), invitation.getToEmail(), invitation.getId()));
        invitation.setUpdateBy(SecurityUtils.userId());
        invitationMapper.updateById(invitation);
        return toVo(invitation);
    }

    public InvitationDtos.PreviewVO preview(Long id) {
        Invitation invitation = requireInvitation(id);
        return new InvitationDtos.PreviewVO(invitation.getSubject(), invitation.getBodySnapshot(),
                invitation.getIcsContent());
    }

    @Transactional
    public InvitationDtos.InvitationVO submit(Long id) {
        Invitation invitation = requireInvitation(id);
        if (!InvitationStatus.DRAFT.name().equals(invitation.getStatus())) {
            throw new BizException(ErrorCode.RECRUIT_INVITATION_STATUS_INVALID);
        }
        invitation.setStatus(InvitationStatus.PENDING_APPROVAL.name());
        invitation.setUpdateBy(SecurityUtils.userId());
        invitationMapper.updateById(invitation);
        int timeoutHours = configService.getInt("approval.timeout.hours", 24);
        eventPublisher.publishEvent(new ApprovalRequestedEvent("INVITATION", id,
                "面试邀约审批：" + invitation.getSubject(), "L2", "SINGLE",
                SecurityUtils.userId(), LocalDateTime.now().plusHours(timeoutHours)));
        auditService.record("INVITATION", "SUBMIT", "INVITATION", String.valueOf(id),
                "SUCCESS", null, null);
        return toVo(invitation);
    }

    @Transactional
    public InvitationDtos.InvitationVO approve(Long id, InvitationDtos.ApprovalRequest request) {
        Invitation invitation = requireInvitation(id);
        LoginUser user = SecurityUtils.requireUser();
        if (!InvitationStatus.PENDING_APPROVAL.name().equals(invitation.getStatus())) {
            throw new BizException(ErrorCode.RECRUIT_INVITATION_STATUS_INVALID);
        }
        if (user.getUserId().equals(invitation.getCreateBy())) {
            throw new BizException(ErrorCode.RECRUIT_INVITE_APPROVER_SELF);
        }
        boolean approved = "APPROVE".equalsIgnoreCase(request.action());
        if (!approved && !"REJECT".equalsIgnoreCase(request.action())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "审批动作仅支持 APPROVE/REJECT");
        }
        invitation.setStatus(approved ? InvitationStatus.APPROVED.name() : InvitationStatus.CANCELED.name());
        invitation.setApprovalUserId(user.getUserId());
        invitation.setApprovalTime(LocalDateTime.now());
        invitation.setApprovalComment(request.comment());
        invitation.setUpdateBy(user.getUserId());
        invitationMapper.updateById(invitation);
        auditService.record("INVITATION", approved ? "APPROVE" : "REJECT", "INVITATION",
                String.valueOf(id), "SUCCESS", Map.of("comment", String.valueOf(request.comment())), null);
        return toVo(invitation);
    }

    public InvitationDtos.SendResult send(Long id) {
        Invitation invitation = requireInvitation(id);
        if (!InvitationStatus.sendable(invitation.getStatus())) {
            throw new BizException(ErrorCode.RECRUIT_INVITATION_STATUS_INVALID);
        }
        if (!configService.getBool("send.enabled", true)) {
            throw new BizException(ErrorCode.SERVICE_UNAVAILABLE, "发信通道已关闭，请联系管理员");
        }
        ensureNotBlacklisted(invitation.getToEmail());

        MailAccount account = mailAccountMapper.selectById(invitation.getAccountId());
        if (account == null || !"0".equals(account.getDelFlag()) || !"ENABLED".equals(account.getStatus())) {
            account = resolveAccount(SecurityUtils.currentUser().orElse(null));
        }
        if (account == null) {
            throw new BizException(ErrorCode.SERVICE_UNAVAILABLE, "没有可用的发信邮箱账户");
        }
        invitation.setAccountId(account.getId());
        invitation.setStatus(InvitationStatus.SENDING.name());
        if (!StringUtils.hasText(invitation.getConfirmToken())) {
            invitation.setConfirmToken(IdGen.token());
        }
        // 发送前按最终邀约 ID 重建 ICS，保证日历 UID 与外部事件一致
        invitation.setIcsContent(buildIcs(invitation.getSubject(), invitation.getBodySnapshot(),
                invitation.getInterviewTime(), invitation.getLocation(), invitation.getToEmail(),
                invitation.getId()));
        invitationMapper.updateById(invitation);

        try {
            String credential = mailOAuthService.credential(account);
            String messageId = mailGateway.send(account.getImapHost(), account.getAccountEmail(),
                    credential, account.getAccountEmail(), account.getDisplayName(),
                    invitation.getToEmail(), invitation.getSubject(), invitation.getBodySnapshot(),
                    invitation.getIcsContent(), "OAUTH2".equalsIgnoreCase(account.getAuthType()));
            invitation.setStatus(InvitationStatus.SENT.name());
            invitation.setSmtpMessageId(messageId);
            invitation.setSentTime(LocalDateTime.now());
            invitation.setNextRetryTime(null);
            invitation.setLastError(null);
            invitationMapper.updateById(invitation);
            syncCalendar(invitation);
            auditService.record("INVITATION", "SEND", "INVITATION", String.valueOf(id),
                    "SUCCESS", Map.of("to", invitation.getToEmail()), null);
            recruitMetrics.inviteSent(true);
            return new InvitationDtos.SendResult(id, invitation.getStatus(), "发送成功");
        } catch (Exception e) {
            handleSendFailure(invitation, e);
            auditService.record("INVITATION", "SEND", "INVITATION", String.valueOf(id),
                    "FAILED", Map.of("to", invitation.getToEmail()), e.getMessage());
            recruitMetrics.inviteSent(false);
            return new InvitationDtos.SendResult(id, invitation.getStatus(), "发送失败：" + e.getMessage());
        }
    }

    /**
     * 扫描到期待重试的邀约并重发，供定时任务调用。
     */
    public int retryDue() {
        List<Invitation> due = invitationMapper.selectList(new LambdaQueryWrapper<Invitation>()
                .eq(Invitation::getStatus, InvitationStatus.APPROVED.name())
                .isNotNull(Invitation::getNextRetryTime)
                .le(Invitation::getNextRetryTime, LocalDateTime.now())
                .lt(Invitation::getRetryCount, MAX_RETRY)
                .eq(Invitation::getDelFlag, "0")
                .last("LIMIT 20"));
        int success = 0;
        for (Invitation invitation : due) {
            try {
                if ("SENT".equals(send(invitation.getId()).status())) {
                    success++;
                }
            } catch (Exception e) {
                log.warn("邀约重试失败 id={}: {}", invitation.getId(), e.getMessage());
            }
        }
        return success;
    }

    /**
     * 批量创建邀约草稿：逐条独立执行，单条失败不阻断其余记录。
     */
    public BatchDtos.BatchDraftResult createBatch(BatchDtos.BatchDraftRequest request) {
        int threshold = configService.getInt("invite.batch.threshold", 20);
        if (request.matchIds().size() > threshold
                && !SecurityUtils.hasPermission("recruit:invitation:batch")) {
            throw new BizException(ErrorCode.FORBIDDEN,
                    "批量创建超过 " + threshold + " 条需要 recruit:invitation:batch 权限");
        }
        List<Long> ids = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (Long matchId : request.matchIds()) {
            try {
                InvitationDtos.InvitationVO vo = draft(new InvitationDtos.DraftRequest(matchId,
                        request.interviewTime(), request.interviewMode(), request.location(),
                        request.interviewer(), request.templateId()));
                ids.add(vo.id());
            } catch (Exception e) {
                errors.add("匹配 " + matchId + "：" + e.getMessage());
            }
        }
        auditService.record("INVITATION", "BATCH_DRAFT", "INVITATION", null, "SUCCESS",
                Map.of("success", ids.size(), "failed", errors.size()), null);
        return new BatchDtos.BatchDraftResult(ids.size(), errors.size(), ids, errors);
    }

    /**
     * 批量发送：超过阈值必须二次确认且具备批量权限（SSD C6 / 9.3）。
     */
    public BatchDtos.BatchSendResult sendBatch(BatchDtos.BatchSendRequest request) {
        int threshold = configService.getInt("invite.batch.threshold", 20);
        if (request.invitationIds().size() > threshold) {
            if (!SecurityUtils.hasPermission("recruit:invitation:batch")) {
                throw new BizException(ErrorCode.FORBIDDEN,
                        "批量发送超过 " + threshold + " 封需要 recruit:invitation:batch 权限");
            }
            if (!request.confirm()) {
                throw new BizException(ErrorCode.BAD_REQUEST, "批量发送需要二次确认");
            }
        }
        List<BatchDtos.BatchSendItem> items = new ArrayList<>();
        int sent = 0;
        int failed = 0;
        for (Long id : request.invitationIds()) {
            try {
                InvitationDtos.SendResult result = send(id);
                if (InvitationStatus.SENT.name().equals(result.status())) {
                    sent++;
                } else {
                    failed++;
                }
                items.add(new BatchDtos.BatchSendItem(id, result.status(), result.message()));
            } catch (Exception e) {
                failed++;
                items.add(new BatchDtos.BatchSendItem(id, "FAILED", e.getMessage()));
            }
        }
        auditService.record("INVITATION", "BATCH_SEND", "INVITATION", null, "SUCCESS",
                Map.of("total", request.invitationIds().size(), "sent", sent, "failed", failed), null);
        return new BatchDtos.BatchSendResult(request.invitationIds().size(), sent, failed, items);
    }

    @Transactional
    public InvitationDtos.InvitationVO cancel(Long id) {
        Invitation invitation = requireInvitation(id);
        if (InvitationStatus.SENT.name().equals(invitation.getStatus())
                || InvitationStatus.REPLIED.name().equals(invitation.getStatus())) {
            throw new BizException(ErrorCode.RECRUIT_INVITATION_STATUS_INVALID, "已发送的邀约不能直接取消");
        }
        invitation.setStatus(InvitationStatus.CANCELED.name());
        invitation.setUpdateBy(SecurityUtils.userId());
        invitationMapper.updateById(invitation);
        return toVo(invitation);
    }

    public PageResult<InvitationDtos.InvitationVO> page(InvitationDtos.InvitationQuery query) {
        int pageNum = query.pageNum() == null || query.pageNum() < 1 ? 1 : query.pageNum();
        int pageSize = query.pageSize() == null || query.pageSize() < 1 ? 10 : query.pageSize();
        LocalDateTime start = StringUtils.hasText(query.startTime()) ? parseTime(query.startTime()) : null;
        LocalDateTime end = StringUtils.hasText(query.endTime()) ? parseTime(query.endTime()) : null;
        LambdaQueryWrapper<Invitation> wrapper = new LambdaQueryWrapper<Invitation>()
                .eq(Invitation::getDelFlag, "0")
                .eq(StringUtils.hasText(query.status()), Invitation::getStatus, query.status())
                .eq(query.jobId() != null, Invitation::getJobId, query.jobId())
                .ge(start != null, Invitation::getCreateTime, start)
                .le(end != null, Invitation::getCreateTime, end)
                .orderByDesc(Invitation::getId);
        dataScopeService.applyByCandidate(wrapper, Invitation::getCandidateId);
        Page<Invitation> page = invitationMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        List<InvitationDtos.InvitationVO> rows = new ArrayList<>();
        for (Invitation invitation : page.getRecords()) {
            rows.add(toVo(invitation));
        }
        return PageResult.of(rows, page.getTotal(), pageNum, pageSize);
    }

    public InvitationDtos.InvitationVO detail(Long id) {
        return toVo(requireInvitation(id));
    }

    public List<InvitationDtos.TemplateVO> templates() {
        return templateMapper.selectList(new LambdaQueryWrapper<InvitationTemplate>()
                        .eq(InvitationTemplate::getDelFlag, "0")
                        .eq(InvitationTemplate::getStatus, "ENABLED")
                        .orderByDesc(InvitationTemplate::getId))
                .stream()
                .map(this::toTemplateVo)
                .toList();
    }

    /**
     * 模板管理列表：包含停用模板，供模板维护页使用。
     */
    public List<InvitationDtos.TemplateVO> adminTemplates() {
        return templateMapper.selectList(new LambdaQueryWrapper<InvitationTemplate>()
                        .eq(InvitationTemplate::getDelFlag, "0")
                        .orderByDesc(InvitationTemplate::getId))
                .stream()
                .map(this::toTemplateVo)
                .toList();
    }

    @Transactional
    public InvitationDtos.TemplateVO saveTemplate(Long id, InvitationDtos.TemplateSaveRequest request) {
        String code = request.templateCode().trim();
        InvitationTemplate exists = templateMapper.selectOne(new LambdaQueryWrapper<InvitationTemplate>()
                .eq(InvitationTemplate::getTemplateCode, code)
                .eq(InvitationTemplate::getDelFlag, "0")
                .last("LIMIT 1"));
        if (exists != null && !exists.getId().equals(id)) {
            throw new BizException(ErrorCode.CONFLICT, "模板编码已存在: " + code);
        }
        InvitationTemplate template = id == null ? new InvitationTemplate() : templateMapper.selectById(id);
        if (template == null || (id != null && !"0".equals(template.getDelFlag()))) {
            throw new BizException(ErrorCode.NOT_FOUND, "邀约模板不存在");
        }
        boolean created = id == null;
        template.setTemplateCode(code);
        template.setTemplateName(request.templateName().trim());
        template.setSubjectTpl(request.subjectTpl());
        template.setBodyTpl(request.bodyTpl());
        template.setVariablesJson(request.variablesJson());
        template.setStatus(StringUtils.hasText(request.status())
                ? request.status().toUpperCase() : "ENABLED");
        template.setIsDefault(Boolean.TRUE.equals(request.isDefault()) ? "1" : "0");
        if (created) {
            template.setChannel("EMAIL");
            template.setVersion(1);
            template.setDelFlag("0");
            templateMapper.insert(template);
        } else {
            templateMapper.updateById(template);
        }
        if ("1".equals(template.getIsDefault())) {
            // 默认模板全局唯一
            InvitationTemplate update = new InvitationTemplate();
            update.setIsDefault("0");
            templateMapper.update(update, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<InvitationTemplate>()
                    .eq(InvitationTemplate::getDelFlag, "0")
                    .ne(InvitationTemplate::getId, template.getId())
                    .eq(InvitationTemplate::getIsDefault, "1"));
        }
        auditService.record("INVITATION_TEMPLATE", created ? "CREATE" : "UPDATE",
                "INVITATION_TEMPLATE", String.valueOf(template.getId()), "SUCCESS",
                Map.of("templateCode", code), null);
        return toTemplateVo(template);
    }

    @Transactional
    public void deleteTemplate(Long id) {
        InvitationTemplate template = templateMapper.selectById(id);
        if (template == null || !"0".equals(template.getDelFlag())) {
            throw new BizException(ErrorCode.NOT_FOUND, "邀约模板不存在");
        }
        if ("1".equals(template.getIsDefault())) {
            throw new BizException(ErrorCode.CONFLICT, "默认模板不能删除，请先设置其他模板为默认");
        }
        template.setDelFlag("2");
        template.setDeletedSeq(id);
        templateMapper.updateById(template);
        auditService.record("INVITATION_TEMPLATE", "DELETE", "INVITATION_TEMPLATE",
                String.valueOf(id), "SUCCESS", null, null);
    }

    @Transactional
    public InvitationDtos.BlacklistVO releaseBlacklist(Long id, String reason) {
        Blacklist blacklist = blacklistMapper.selectById(id);
        if (blacklist == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "黑名单记录不存在");
        }
        if (!"ACTIVE".equals(blacklist.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "该记录已解除");
        }
        blacklist.setStatus("RELEASED");
        blacklist.setReleaseBy(SecurityUtils.userId());
        blacklist.setReleaseTime(LocalDateTime.now());
        blacklist.setReleaseReason(reason);
        blacklistMapper.updateById(blacklist);
        auditService.record("BLACKLIST", "RELEASE", "BLACKLIST", String.valueOf(id),
                "SUCCESS", Map.of("reason", String.valueOf(reason)), null);
        return new InvitationDtos.BlacklistVO(blacklist.getId(), blacklist.getEmailMask(),
                blacklist.getPhoneMask(), blacklist.getSource(), blacklist.getReason(),
                blacklist.getStatus(), LocalDateTime.now());
    }

    @Transactional
    public InvitationDtos.BlacklistVO addBlacklist(InvitationDtos.BlacklistRequest request) {
        String email = request.email() == null ? "" : request.email().trim();
        if (!StringUtils.hasText(email)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "邮箱不能为空");
        }
        Blacklist blacklist = new Blacklist();
        blacklist.setCandidateId(request.candidateId());
        blacklist.setEmailHash(MaskUtil.sha256(email.toLowerCase()));
        blacklist.setEmailMask(MaskUtil.maskEmail(email));
        blacklist.setSource(StringUtils.hasText(request.source()) ? request.source() : "MANUAL");
        blacklist.setReason(request.reason());
        blacklist.setStatus("ACTIVE");
        blacklistMapper.insert(blacklist);
        return new InvitationDtos.BlacklistVO(blacklist.getId(), blacklist.getEmailMask(), blacklist.getPhoneMask(),
                blacklist.getSource(), blacklist.getReason(), blacklist.getStatus(), LocalDateTime.now());
    }

    public PageResult<InvitationDtos.BlacklistVO> listBlacklist(String status, int pageNum, int pageSize) {
        Page<Blacklist> page = blacklistMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<Blacklist>()
                        .eq(StringUtils.hasText(status), Blacklist::getStatus,
                                StringUtils.hasText(status) ? status.toUpperCase() : null)
                        .orderByDesc(Blacklist::getId));
        return PageResult.of(page.getRecords().stream()
                        .map(b -> new InvitationDtos.BlacklistVO(b.getId(), b.getEmailMask(), b.getPhoneMask(),
                                b.getSource(), b.getReason(), b.getStatus(), null))
                        .toList(),
                page.getTotal(), pageNum, pageSize);
    }

    private InvitationDtos.TemplateVO toTemplateVo(InvitationTemplate template) {
        return new InvitationDtos.TemplateVO(template.getId(), template.getTemplateCode(),
                template.getTemplateName(), template.getSubjectTpl(), template.getBodyTpl(),
                template.getVariablesJson(), "1".equals(template.getIsDefault()), template.getStatus());
    }

    public Invitation requireInvitation(Long id) {
        Invitation invitation = invitationMapper.selectById(id);
        if (invitation == null || !"0".equals(invitation.getDelFlag())) {
            throw new BizException(ErrorCode.RECRUIT_INVITATION_NOT_FOUND);
        }
        dataScopeService.assertCandidate(invitation.getCandidateId());
        return invitation;
    }

    private void handleSendFailure(Invitation invitation, Exception e) {
        int retry = invitation.getRetryCount() == null ? 0 : invitation.getRetryCount();
        retry++;
        invitation.setRetryCount(retry);
        invitation.setLastError(truncate(e.getMessage()));
        if (retry >= MAX_RETRY) {
            invitation.setStatus(InvitationStatus.FAILED.name());
            invitation.setNextRetryTime(null);
        } else {
            // 退避：1 / 5 / 15 分钟
            int minutes = retry == 1 ? 1 : (retry == 2 ? 5 : 15);
            invitation.setStatus(InvitationStatus.APPROVED.name());
            invitation.setNextRetryTime(LocalDateTime.now().plusMinutes(minutes));
        }
        invitationMapper.updateById(invitation);
    }

    private void ensureNotBlacklisted(String email) {
        if (!StringUtils.hasText(email)) {
            return;
        }
        Long count = blacklistMapper.selectCount(new LambdaQueryWrapper<Blacklist>()
                .eq(Blacklist::getEmailHash, MaskUtil.sha256(email.toLowerCase()))
                .eq(Blacklist::getStatus, "ACTIVE"));
        if (count != null && count > 0) {
            throw new BizException(ErrorCode.RECRUIT_BLACKLISTED);
        }
    }

    private String resolveEmail(Candidate candidate, MatchRecord match) {
        String email = aesCipher.decrypt(candidate.getEmailEnc());
        if (StringUtils.hasText(email)) {
            return email;
        }
        Resume resume = resumeMapper.selectById(match.getResumeId());
        if (resume != null) {
            email = aesCipher.decrypt(resume.getEmailEnc());
            if (StringUtils.hasText(email)) {
                return email;
            }
            if (resume.getMailId() != null) {
                MailMessage mail = mailMessageMapper.selectById(resume.getMailId());
                if (mail != null && StringUtils.hasText(mail.getFromAddr())) {
                    return mail.getFromAddr();
                }
            }
        }
        return null;
    }

    private MailAccount resolveAccount(LoginUser user) {
        List<MailAccount> accounts = mailAccountMapper.selectList(new LambdaQueryWrapper<MailAccount>()
                .eq(MailAccount::getDelFlag, "0")
                .eq(MailAccount::getStatus, "ENABLED")
                .orderByDesc(MailAccount::getId));
        if (accounts.isEmpty()) {
            throw new BizException(ErrorCode.SERVICE_UNAVAILABLE, "请先授权一个可用的发信邮箱");
        }
        if (user != null) {
            Optional<MailAccount> own = accounts.stream()
                    .filter(a -> user.getUserId().equals(a.getOwnerUserId()))
                    .findFirst();
            if (own.isPresent()) {
                return own.get();
            }
        }
        return accounts.get(0);
    }

    private InvitationTemplate resolveTemplate(Long templateId) {
        InvitationTemplate template = templateId == null
                ? templateMapper.selectOne(new LambdaQueryWrapper<InvitationTemplate>()
                        .eq(InvitationTemplate::getDelFlag, "0")
                        .eq(InvitationTemplate::getStatus, "ENABLED")
                        .eq(InvitationTemplate::getIsDefault, "1")
                        .last("LIMIT 1"))
                : templateMapper.selectById(templateId);
        if (template == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "邀约模板不存在，请先配置默认模板");
        }
        return template;
    }

    private Map<String, String> variables(Candidate candidate, Job job, LocalDateTime interviewTime,
                                          String mode, String location, String interviewer) {
        Map<String, String> map = new HashMap<>();
        map.put("candidateName", candidate.getName() == null ? "候选人" : candidate.getName());
        map.put("jobTitle", job.getTitle() == null ? "" : job.getTitle());
        map.put("interviewTime", interviewTime == null ? "" : interviewTime.format(DISPLAY_FORMAT));
        map.put("interviewMode", modeLabel(mode));
        map.put("location", location);
        map.put("interviewer", interviewer);
        map.put("companyName", configService.get("invite.company.name", "示例科技"));
        return map;
    }

    private String render(String template, Map<String, String> variables) {
        String result = template == null ? "" : template;
        for (Map.Entry<String, String> entry : variables.entrySet()) {
            result = result.replace("${" + entry.getKey() + "}", entry.getValue() == null ? "" : entry.getValue());
        }
        return result;
    }

    private String modeLabel(String mode) {
        if (mode == null) {
            return "";
        }
        return switch (mode.toUpperCase()) {
            case "VIDEO" -> "视频面试";
            case "ONSITE" -> "现场面试";
            case "PHONE" -> "电话面试";
            default -> mode;
        };
    }

    private LocalDateTime parseTime(String value) {
        if (!StringUtils.hasText(value)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "面试时间不能为空");
        }
        String normalized = value.trim().replace('T', ' ');
        try {
            if (normalized.length() == 16) {
                return LocalDateTime.parse(normalized, DISPLAY_FORMAT);
            }
            if (normalized.length() >= 19) {
                return LocalDateTime.parse(normalized.substring(0, 19),
                        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            }
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "面试时间格式应为 yyyy-MM-dd HH:mm");
        }
    }

    /**
     * 发送成功后同步外部日历（P1 FR-INVITE-05）。失败仅记录审计，不影响发信结果。
     */
    private void syncCalendar(Invitation invitation) {
        if (!calendarProvider.available()) {
            return;
        }
        try {
            String eventId = calendarProvider.publish(invitation, invitation.getIcsContent());
            if (StringUtils.hasText(eventId)) {
                invitation.setCalendarProvider(calendarProvider.providerName());
                invitation.setCalendarEventId(eventId);
                invitation.setCalendarStatus("ACTIVE");
                invitation.setCalendarSyncTime(LocalDateTime.now());
                invitationMapper.updateById(invitation);
                auditService.record("INVITATION", "CALENDAR_SYNC", "INVITATION",
                        String.valueOf(invitation.getId()), "SUCCESS",
                        Map.of("provider", calendarProvider.providerName()), null);
            }
        } catch (Exception e) {
            log.warn("邀约日历同步失败 id={}: {}", invitation.getId(), e.getMessage());
            auditService.record("INVITATION", "CALENDAR_SYNC", "INVITATION",
                    String.valueOf(invitation.getId()), "FAILED",
                    Map.of("provider", calendarProvider.providerName()), e.getMessage());
        }
    }

    /**
     * 日历双向同步：拉取外部事件状态并回写邀约（P1 FR-INVITE-05）。
     * 返回状态发生变化的邀约数量。
     */
    public int syncCalendarStatuses() {
        if (!calendarProvider.available()) {
            return 0;
        }
        List<Invitation> invitations = invitationMapper.selectList(new LambdaQueryWrapper<Invitation>()
                .eq(Invitation::getDelFlag, "0")
                .isNotNull(Invitation::getCalendarEventId)
                .in(Invitation::getStatus, List.of(InvitationStatus.SENT.name(),
                        InvitationStatus.REPLIED.name()))
                .orderByDesc(Invitation::getSentTime)
                .last("LIMIT 50"));
        int changed = 0;
        for (Invitation invitation : invitations) {
            try {
                CalendarProvider.CalendarEventState state =
                        calendarProvider.fetch(invitation.getCalendarEventId());
                if (state == null || !StringUtils.hasText(state.status())) {
                    continue;
                }
                if (!java.util.Objects.equals(state.status(), invitation.getCalendarStatus())) {
                    invitation.setCalendarStatus(state.status());
                    invitation.setCalendarSyncTime(LocalDateTime.now());
                    invitationMapper.updateById(invitation);
                    changed++;
                    auditService.record("INVITATION", "CALENDAR_PULL", "INVITATION",
                            String.valueOf(invitation.getId()), "SUCCESS",
                            Map.of("calendarStatus", state.status(),
                                    "attendeeStatus", state.attendeeStatus() == null
                                            ? "" : state.attendeeStatus()), null);
                }
            } catch (Exception e) {
                log.warn("邀约日历状态同步失败 id={}: {}", invitation.getId(), e.getMessage());
            }
        }
        return changed;
    }

    private String buildIcs(String subject, String body, LocalDateTime interviewTime, String location,
                            String toEmail, Long invitationId) {
        if (interviewTime == null) {
            return null;
        }
        String uid = (invitationId == null || invitationId == 0L ? IdGen.taskNo() : String.valueOf(invitationId))
                + "@recruit-agent";
        String now = LocalDateTime.now().format(ICS_FORMAT);
        String start = interviewTime.format(ICS_FORMAT);
        String end = interviewTime.plusHours(1).format(ICS_FORMAT);
        return String.join("\r\n",
                "BEGIN:VCALENDAR",
                "VERSION:2.0",
                "PRODID:-//Recruit Agent//Interview//CN",
                "CALSCALE:GREGORIAN",
                "METHOD:REQUEST",
                "BEGIN:VEVENT",
                "UID:" + uid,
                "DTSTAMP:" + now + "Z",
                "DTSTART;TZID=Asia/Shanghai:" + start,
                "DTEND;TZID=Asia/Shanghai:" + end,
                "SUMMARY:" + escapeIcs(StringUtils.hasText(subject) ? subject : "面试邀约"),
                "LOCATION:" + escapeIcs(location),
                "DESCRIPTION:" + escapeIcs(stripHtml(body)),
                "ATTENDEE;ROLE=REQ-PARTICIPANT;RSVP=TRUE:mailto:" + toEmail,
                "STATUS:CONFIRMED",
                "END:VEVENT",
                "END:VCALENDAR");
    }

    private String stripHtml(String html) {
        if (html == null) {
            return "";
        }
        return html.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
    }

    private String escapeIcs(String value) {
        return value == null ? "" : value.replace("\\", "\\\\")
                .replace(";", "\\;").replace(",", "\\,").replace("\n", "\\n");
    }

    private InvitationDtos.InvitationVO toVo(Invitation invitation) {
        Candidate candidate = candidateMapper.selectById(invitation.getCandidateId());
        Job job = jobMapper.selectById(invitation.getJobId());
        return new InvitationDtos.InvitationVO(invitation.getId(), invitation.getMatchId(),
                invitation.getCandidateId(), candidate == null ? null : candidate.getName(),
                invitation.getJobId(), job == null ? null : job.getTitle(), invitation.getToEmail(),
                invitation.getSubject(), invitation.getInterviewTime(), invitation.getInterviewMode(),
                invitation.getLocation(), invitation.getInterviewer(), invitation.getStatus(),
                invitation.getApprovalComment(), invitation.getSentTime(), invitation.getRetryCount(),
                invitation.getLastError(), invitation.getCreateTime(), invitation.getIcsContent(),
                invitation.getConfirmToken(), invitation.getResponseStatus(),
                invitation.getCalendarProvider(), invitation.getCalendarStatus(),
                invitation.getCalendarSyncTime());
    }

    private String truncate(String message) {
        if (message == null) {
            return null;
        }
        return message.length() > 1000 ? message.substring(0, 1000) : message;
    }
}
