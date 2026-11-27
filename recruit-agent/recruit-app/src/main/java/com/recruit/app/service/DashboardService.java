package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.domain.entity.AuditAlert;
import com.recruit.domain.entity.Candidate;
import com.recruit.domain.entity.Invitation;
import com.recruit.domain.entity.MailMessage;
import com.recruit.domain.entity.MatchRecord;
import com.recruit.domain.entity.Resume;
import com.recruit.domain.entity.Task;
import com.recruit.infra.mapper.AuditAlertMapper;
import com.recruit.infra.mapper.CandidateMapper;
import com.recruit.infra.mapper.InvitationMapper;
import com.recruit.infra.mapper.MailMessageMapper;
import com.recruit.infra.mapper.MatchMapper;
import com.recruit.infra.mapper.ResumeMapper;
import com.recruit.infra.mapper.TaskMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 招聘工作台汇总数据。
 */
@Service
@RequiredArgsConstructor
public class DashboardService {

    private final MailMessageMapper mailMessageMapper;
    private final ResumeMapper resumeMapper;
    private final CandidateMapper candidateMapper;
    private final MatchMapper matchMapper;
    private final InvitationMapper invitationMapper;
    private final TaskMapper taskMapper;
    private final AuditAlertMapper auditAlertMapper;

    public Map<String, Object> summary() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mails", mapOf(
                "total", countMail(null),
                "today", mailMessageMapper.selectCount(new LambdaQueryWrapper<MailMessage>()
                        .eq(MailMessage::getDelFlag, "0")
                        .ge(MailMessage::getReceivedTime, LocalDate.now().atStartOfDay())),
                "resume", countMail("RESUME"),
                "needReview", countMail("NEED_REVIEW"),
                "parseFailed", countMail("PARSE_FAILED")));
        result.put("resumes", mapOf(
                "total", resumeMapper.selectCount(new LambdaQueryWrapper<Resume>()
                        .eq(Resume::getDelFlag, "0")),
                "pendingReview", resumeMapper.selectCount(new LambdaQueryWrapper<Resume>()
                        .eq(Resume::getDelFlag, "0")
                        .ne(Resume::getParseStatus, "SUCCESS")),
                "candidates", candidateMapper.selectCount(new LambdaQueryWrapper<Candidate>()
                        .eq(Candidate::getDelFlag, "0"))));
        result.put("matches", mapOf(
                "total", matchMapper.selectCount(new LambdaQueryWrapper<MatchRecord>()
                        .eq(MatchRecord::getDelFlag, "0")),
                "pendingDecision", matchMapper.selectCount(new LambdaQueryWrapper<MatchRecord>()
                        .eq(MatchRecord::getDelFlag, "0")
                        .eq(MatchRecord::getDecision, "PENDING")),
                "recommend", matchMapper.selectCount(new LambdaQueryWrapper<MatchRecord>()
                        .eq(MatchRecord::getDelFlag, "0")
                        .eq(MatchRecord::getAiConclusion, "RECOMMEND"))));
        result.put("invitations", mapOf(
                "total", countInvitation(null),
                "draft", countInvitation("DRAFT"),
                "pendingApproval", countInvitation("PENDING_APPROVAL"),
                "sent", invitationMapper.selectCount(new LambdaQueryWrapper<Invitation>()
                        .eq(Invitation::getDelFlag, "0")
                        .in(Invitation::getStatus, "SENT", "REPLIED")),
                "replied", countInvitation("REPLIED"),
                "bounced", countInvitation("BOUNCED"),
                "unsubscribed", countInvitation("UNSUBSCRIBED")));
        result.put("tasks", mapOf(
                "total", taskMapper.selectCount(null),
                "running", taskMapper.selectCount(new LambdaQueryWrapper<Task>()
                        .in(Task::getStatus, "QUEUED", "RUNNING")),
                "failed", taskMapper.selectCount(new LambdaQueryWrapper<Task>()
                        .eq(Task::getStatus, "FAILED"))));
        result.put("alerts", mapOf(
                "open", auditAlertMapper.selectCount(new LambdaQueryWrapper<AuditAlert>()
                        .eq(AuditAlert::getStatus, "OPEN")),
                "last24h", auditAlertMapper.selectCount(new LambdaQueryWrapper<AuditAlert>()
                        .ge(AuditAlert::getCreateTime, LocalDateTime.now().minusHours(24)))));
        return result;
    }

    private Long countMail(String status) {
        return mailMessageMapper.selectCount(new LambdaQueryWrapper<MailMessage>()
                .eq(MailMessage::getDelFlag, "0")
                .eq(status != null, MailMessage::getClassifyStatus, status));
    }

    private Long countInvitation(String status) {
        return invitationMapper.selectCount(new LambdaQueryWrapper<Invitation>()
                .eq(Invitation::getDelFlag, "0")
                .eq(status != null, Invitation::getStatus, status));
    }

    private Map<String, Object> mapOf(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return map;
    }
}
