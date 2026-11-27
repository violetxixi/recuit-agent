package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.app.event.ApprovalRequestedEvent;
import com.recruit.common.api.PageResult;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.common.security.LoginUser;
import com.recruit.common.security.SecurityUtils;
import com.recruit.common.util.IdGen;
import com.recruit.domain.dto.AgentDtos;
import com.recruit.domain.dto.ApprovalDtos;
import com.recruit.domain.dto.InvitationDtos;
import com.recruit.domain.entity.Approval;
import com.recruit.domain.entity.Invitation;
import com.recruit.domain.enums.ApprovalStatus;
import com.recruit.infra.mapper.ApprovalMapper;
import com.recruit.infra.mapper.InvitationMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 统一审批中心：邀约与高风险工具调用共用一个待办队列。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ApprovalService {

    private static final String BIZ_INVITATION = "INVITATION";
    private static final String BIZ_TOOL = "TOOL";
    private static final String STATUS_WAIT_APPROVAL = "WAIT_APPROVAL";

    private final ApprovalMapper approvalMapper;
    private final InvitationMapper invitationMapper;
    private final InvitationService invitationService;
    private final ToolInvocationService toolInvocationService;
    private final AuditService auditService;
    private final RecruitMetrics recruitMetrics;

    @EventListener
    public void onRequested(ApprovalRequestedEvent event) {
        Long exists = approvalMapper.selectCount(new LambdaQueryWrapper<Approval>()
                .eq(Approval::getBizType, event.bizType())
                .eq(Approval::getBizId, event.bizId()));
        if (exists != null && exists > 0) {
            return;
        }
        Approval approval = new Approval();
        approval.setApprovalNo("AP-" + IdGen.taskNo().substring(1));
        approval.setBizType(event.bizType());
        approval.setBizId(event.bizId());
        approval.setTitle(event.title() == null ? event.bizType() + " #" + event.bizId() : event.title());
        approval.setRiskLevel(StringUtils.hasText(event.riskLevel()) ? event.riskLevel() : "L2");
        approval.setApprovalMode(StringUtils.hasText(event.approvalMode()) ? event.approvalMode() : "SINGLE");
        approval.setRequiredCount("DUAL".equals(approval.getApprovalMode()) ? 2 : 1);
        approval.setApprovedCount(0);
        approval.setStatus(ApprovalStatus.PENDING.name());
        approval.setApplicantId(event.applicantId());
        approval.setExpireTime(event.expireTime());
        approval.setCreateTime(LocalDateTime.now());
        approvalMapper.insert(approval);
        auditService.record("APPROVAL", "CREATE", "APPROVAL", String.valueOf(approval.getId()),
                "SUCCESS", Map.of("bizType", approval.getBizType(), "bizId", approval.getBizId()), null);
    }

    public PageResult<ApprovalDtos.ApprovalVO> page(ApprovalDtos.ApprovalQuery query) {
        LoginUser user = SecurityUtils.requireUser();
        int pageNum = query.pageNum() == null || query.pageNum() < 1 ? 1 : query.pageNum();
        int pageSize = query.pageSize() == null || query.pageSize() < 1 ? 10 : query.pageSize();
        LambdaQueryWrapper<Approval> wrapper = new LambdaQueryWrapper<Approval>()
                .eq(StringUtils.hasText(query.bizType()), Approval::getBizType, query.bizType())
                .eq(StringUtils.hasText(query.status()), Approval::getStatus, query.status())
                .eq(Boolean.TRUE.equals(query.mine()), Approval::getApplicantId, user.getUserId())
                .orderByDesc(Approval::getId);
        Page<Approval> page = approvalMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        List<ApprovalDtos.ApprovalVO> rows = page.getRecords().stream().map(this::toVo).toList();
        return PageResult.of(rows, page.getTotal(), pageNum, pageSize);
    }

    public ApprovalDtos.ApprovalVO detail(Long id) {
        return toVo(require(id));
    }

    /**
     * 按业务类型与业务 ID 查找审批单，供对话内审批卡片使用。
     */
    public ApprovalDtos.ApprovalVO findByBiz(String bizType, Long bizId) {
        Approval approval = approvalMapper.selectOne(new LambdaQueryWrapper<Approval>()
                .eq(Approval::getBizType, bizType)
                .eq(Approval::getBizId, bizId)
                .last("LIMIT 1"));
        return approval == null ? null : toVo(approval);
    }

    public ApprovalDtos.PendingCount pendingCount() {
        LoginUser user = SecurityUtils.requireUser();
        Long pending = approvalMapper.selectCount(new LambdaQueryWrapper<Approval>()
                .eq(Approval::getStatus, ApprovalStatus.PENDING.name()));
        Long mine = approvalMapper.selectCount(new LambdaQueryWrapper<Approval>()
                .eq(Approval::getStatus, ApprovalStatus.PENDING.name())
                .ne(Approval::getApplicantId, user.getUserId()));
        return new ApprovalDtos.PendingCount(pending == null ? 0 : pending, mine == null ? 0 : mine);
    }

    @Transactional
    public ApprovalDtos.ApprovalVO handle(Long id, ApprovalDtos.HandleRequest request) {
        Approval approval = require(id);
        LoginUser user = SecurityUtils.requireUser();
        if (!ApprovalStatus.pending(approval.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "该审批已处理");
        }
        if (user.getUserId().equals(approval.getApplicantId())) {
            throw new BizException(ErrorCode.RECRUIT_INVITE_APPROVER_SELF);
        }
        if (approval.getExpireTime() != null && approval.getExpireTime().isBefore(LocalDateTime.now())) {
            expire(approval);
            throw new BizException(ErrorCode.CONFLICT, "审批已超时");
        }
        if ("DUAL".equals(approval.getApprovalMode()) && containsApprover(approval.getApproverIds(), user.getUserId())) {
            throw new BizException(ErrorCode.CONFLICT, "双人复核需由不同审批人完成");
        }
        boolean approve = "APPROVE".equalsIgnoreCase(request.action());
        if (!approve && !"REJECT".equalsIgnoreCase(request.action())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "审批动作仅支持 APPROVE/REJECT");
        }

        if (!approve) {
            delegate(approval, "REJECT", request.comment());
            approval.setStatus(ApprovalStatus.REJECTED.name());
            approval.setLastComment(request.comment());
            approval.setApproverIds(appendApprover(approval.getApproverIds(), user.getUserId()));
            approval.setFinishTime(LocalDateTime.now());
            approvalMapper.updateById(approval);
            auditService.record("APPROVAL", "REJECT", approval.getBizType(),
                    String.valueOf(approval.getBizId()), "SUCCESS",
                    Map.of("approvalId", id, "comment", String.valueOf(request.comment())), null);
            recruitMetrics.approvalHandled("REJECT");
            return toVo(approval);
        }

        boolean finished = delegateApprove(approval, request.comment());
        int approved = approval.getApprovedCount() == null ? 0 : approval.getApprovedCount();
        approval.setApprovedCount(approved + 1);
        approval.setApproverIds(appendApprover(approval.getApproverIds(), user.getUserId()));
        approval.setLastComment(request.comment());
        if (finished) {
            approval.setStatus(ApprovalStatus.APPROVED.name());
            approval.setFinishTime(LocalDateTime.now());
        }
        approvalMapper.updateById(approval);
        auditService.record("APPROVAL", "APPROVE", approval.getBizType(),
                String.valueOf(approval.getBizId()), "SUCCESS",
                Map.of("approvalId", id, "comment", String.valueOf(request.comment())), null);
        recruitMetrics.approvalHandled(finished ? "APPROVE" : "PARTIAL");
        return toVo(approval);
    }

    /**
     * 审批超时扫描，供定时任务调用。
     */
    public int expireDue() {
        List<Approval> expired = approvalMapper.selectList(new LambdaQueryWrapper<Approval>()
                .eq(Approval::getStatus, ApprovalStatus.PENDING.name())
                .isNotNull(Approval::getExpireTime)
                .lt(Approval::getExpireTime, LocalDateTime.now())
                .last("LIMIT 50"));
        for (Approval approval : expired) {
            expire(approval);
        }
        return expired.size();
    }

    public Approval require(Long id) {
        Approval approval = approvalMapper.selectById(id);
        if (approval == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "审批单不存在");
        }
        return approval;
    }

    private void expire(Approval approval) {
        approval.setStatus(ApprovalStatus.EXPIRED.name());
        approval.setFinishTime(LocalDateTime.now());
        approvalMapper.updateById(approval);
        if (approval.getBizId() != null && BIZ_INVITATION.equals(approval.getBizType())) {
            Invitation invitation = invitationMapper.selectById(approval.getBizId());
            if (invitation != null && "PENDING_APPROVAL".equals(invitation.getStatus())) {
                invitation.setStatus("CANCELED");
                invitation.setApprovalComment("审批超时自动取消");
                invitationMapper.updateById(invitation);
            }
        }
        auditService.record("APPROVAL", "EXPIRE", approval.getBizType(),
                String.valueOf(approval.getBizId()), "SUCCESS", null, "审批超时");
    }

    private boolean delegateApprove(Approval approval, String comment) {
        if (BIZ_INVITATION.equals(approval.getBizType())) {
            invitationService.approve(approval.getBizId(),
                    new InvitationDtos.ApprovalRequest("APPROVE", comment));
            return true;
        }
        if (BIZ_TOOL.equals(approval.getBizType())) {
            AgentDtos.InvokeResult result = toolInvocationService.approve(approval.getBizId(),
                    new AgentDtos.ApprovalRequest("APPROVE", comment));
            return !STATUS_WAIT_APPROVAL.equals(result.status());
        }
        throw new BizException(ErrorCode.BAD_REQUEST, "不支持的审批业务类型: " + approval.getBizType());
    }

    private void delegate(Approval approval, String action, String comment) {
        if (BIZ_INVITATION.equals(approval.getBizType())) {
            invitationService.approve(approval.getBizId(),
                    new InvitationDtos.ApprovalRequest(action, comment));
            return;
        }
        if (BIZ_TOOL.equals(approval.getBizType())) {
            toolInvocationService.approve(approval.getBizId(),
                    new AgentDtos.ApprovalRequest(action, comment));
            return;
        }
        throw new BizException(ErrorCode.BAD_REQUEST, "不支持的审批业务类型: " + approval.getBizType());
    }

    private boolean containsApprover(String approverIds, Long userId) {
        if (!StringUtils.hasText(approverIds)) {
            return false;
        }
        for (String item : approverIds.split(",")) {
            if (String.valueOf(userId).equals(item.trim())) {
                return true;
            }
        }
        return false;
    }

    private String appendApprover(String approverIds, Long userId) {
        if (!StringUtils.hasText(approverIds)) {
            return String.valueOf(userId);
        }
        return approverIds + "," + userId;
    }

    private ApprovalDtos.ApprovalVO toVo(Approval approval) {
        return new ApprovalDtos.ApprovalVO(approval.getId(), approval.getApprovalNo(),
                approval.getBizType(), approval.getBizId(), approval.getTitle(),
                approval.getRiskLevel(), approval.getApprovalMode(), approval.getRequiredCount(),
                approval.getApprovedCount(), approval.getStatus(), approval.getApplicantId(),
                approval.getApproverIds(), approval.getLastComment(), approval.getExpireTime(),
                approval.getFinishTime(), approval.getCreateTime());
    }
}
