package com.recruit.interview.dto;

/**
 * 重复邀约预校验结果。
 * <p>
 * 前端在「选择岗位 + 候选人」后立即调用，命中时给出明确提示并禁止发送；
 * 后端创建时仍会用数据库唯一键兜底，防止并发重复提交。
 */
public class InterviewDuplicateVO {

    /** 是否已存在该简历 + 岗位的邀约 */
    private boolean exists;

    /** 已存在的邀约 id（不存在时为空） */
    private Long invitationId;

    /** 已存在的邀约状态（不存在时为空） */
    private String status;

    public InterviewDuplicateVO() {
    }

    public InterviewDuplicateVO(boolean exists, Long invitationId, String status) {
        this.exists = exists;
        this.invitationId = invitationId;
        this.status = status;
    }

    public boolean isExists() { return exists; }
    public void setExists(boolean exists) { this.exists = exists; }

    public Long getInvitationId() { return invitationId; }
    public void setInvitationId(Long invitationId) { this.invitationId = invitationId; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
