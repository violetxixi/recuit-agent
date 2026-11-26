package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.domain.dto.PublicDtos;
import com.recruit.domain.entity.Candidate;
import com.recruit.domain.entity.Invitation;
import com.recruit.domain.entity.Job;
import com.recruit.domain.enums.InvitationResponseStatus;
import com.recruit.infra.mapper.CandidateMapper;
import com.recruit.infra.mapper.InvitationMapper;
import com.recruit.infra.mapper.JobMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 候选人只读确认页：凭令牌查看邀约并反馈参加/婉拒/改期。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PublicInvitationService {

    private final InvitationMapper invitationMapper;
    private final JobMapper jobMapper;
    private final CandidateMapper candidateMapper;
    private final ConfigService configService;
    private final AuditService auditService;

    public PublicDtos.PublicInvitationVO view(String token) {
        Invitation invitation = requireByToken(token);
        if ("DRAFT".equals(invitation.getStatus()) || "CANCELED".equals(invitation.getStatus())) {
            throw new BizException(ErrorCode.NOT_FOUND, "该邀约已失效");
        }
        Job job = jobMapper.selectById(invitation.getJobId());
        Candidate candidate = candidateMapper.selectById(invitation.getCandidateId());
        return new PublicDtos.PublicInvitationVO(
                candidate == null ? null : candidate.getName(),
                job == null ? null : job.getTitle(),
                configService.get("invite.company.name", "示例科技"),
                invitation.getInterviewTime(), invitation.getInterviewMode(),
                invitation.getLocation(), invitation.getInterviewer(), invitation.getStatus(),
                invitation.getResponseStatus(), invitation.getResponseNote(),
                invitation.getResponseTime());
    }

    @Transactional
    public PublicDtos.RespondResult respond(String token, PublicDtos.RespondRequest request) {
        Invitation invitation = requireByToken(token);
        if (!"SENT".equals(invitation.getStatus()) && !"REPLIED".equals(invitation.getStatus())) {
            throw new BizException(ErrorCode.RECRUIT_INVITATION_STATUS_INVALID, "当前邀约不可反馈");
        }
        if (StringUtils.hasText(invitation.getResponseStatus())
                && !InvitationResponseStatus.PENDING.name().equals(invitation.getResponseStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "您已反馈过该邀约");
        }
        String action = request.action() == null ? "" : request.action().toUpperCase();
        InvitationResponseStatus response = switch (action) {
            case "ACCEPT" -> InvitationResponseStatus.ACCEPTED;
            case "DECLINE" -> InvitationResponseStatus.DECLINED;
            case "RESCHEDULE" -> InvitationResponseStatus.RESCHEDULE_REQUESTED;
            default -> throw new BizException(ErrorCode.BAD_REQUEST, "反馈动作仅支持 ACCEPT/DECLINE/RESCHEDULE");
        };
        String note = StringUtils.hasText(request.note()) ? request.note() : request.preferredTime();
        invitation.setStatus("REPLIED");
        invitation.setResponseStatus(response.name());
        invitation.setResponseTime(LocalDateTime.now());
        invitation.setResponseNote(truncate(note));
        invitation.setReplyTime(LocalDateTime.now());
        invitationMapper.updateById(invitation);

        if (response == InvitationResponseStatus.ACCEPTED) {
            Candidate candidate = candidateMapper.selectById(invitation.getCandidateId());
            if (candidate != null) {
                candidate.setStatus("INTERVIEWING");
                candidateMapper.updateById(candidate);
            }
        }
        auditService.record("INVITATION", "CANDIDATE_RESPONSE", "INVITATION",
                String.valueOf(invitation.getId()), "SUCCESS",
                Map.of("response", response.name()), null);
        String message = switch (response) {
            case ACCEPTED -> "已确认参加，期待与您见面";
            case DECLINED -> "已记录您的反馈，感谢回复";
            default -> "已收到改期申请，招聘团队会尽快与您联系";
        };
        return new PublicDtos.RespondResult(invitation.getStatus(), response.name(), message);
    }

    public Invitation requireByToken(String token) {
        if (!StringUtils.hasText(token)) {
            throw new BizException(ErrorCode.NOT_FOUND, "邀约不存在");
        }
        Invitation invitation = invitationMapper.selectOne(new LambdaQueryWrapper<Invitation>()
                .eq(Invitation::getConfirmToken, token)
                .eq(Invitation::getDelFlag, "0")
                .last("LIMIT 1"));
        if (invitation == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "邀约不存在或链接已失效");
        }
        return invitation;
    }

    private String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() > 500 ? value.substring(0, 500) : value;
    }
}
