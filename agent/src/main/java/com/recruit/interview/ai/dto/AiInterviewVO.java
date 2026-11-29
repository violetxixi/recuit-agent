package com.recruit.interview.ai.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * AI 面试场次管理端视图对象（招聘方使用）。
 * <p>
 * 包含场次基础信息、候选人访问链接、完整问答记录与评分报告，
 * 供「面试邀约」页面创建场次、复制链接、查看报告。
 */
public class AiInterviewVO {

    private Long id;

    /** 来源面试邀约 id */
    private Long invitationId;

    private Long resumeId;

    private Long jdId;

    private String jdTitle;

    private String candidateName;

    private String candidateEmail;

    /** CREATED / IN_PROGRESS / COMPLETED / CANCELLED / EXPIRED */
    private String status;

    private Integer totalRounds;

    private Integer answeredRounds;

    private Integer currentRound;

    private LocalDateTime expireAt;

    private LocalDateTime startedAt;

    private LocalDateTime finishedAt;

    /** 候选人免登录访问地址（前端面试房间页 + token） */
    private String roomUrl;

    private LocalDateTime createTime;

    /** 完整问答记录（按轮次升序） */
    private List<AiInterviewQaVO> qaList;

    /** 评分报告（仅 COMPLETED 时有值） */
    private AiInterviewReportVO report;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getInvitationId() { return invitationId; }
    public void setInvitationId(Long invitationId) { this.invitationId = invitationId; }

    public Long getResumeId() { return resumeId; }
    public void setResumeId(Long resumeId) { this.resumeId = resumeId; }

    public Long getJdId() { return jdId; }
    public void setJdId(Long jdId) { this.jdId = jdId; }

    public String getJdTitle() { return jdTitle; }
    public void setJdTitle(String jdTitle) { this.jdTitle = jdTitle; }

    public String getCandidateName() { return candidateName; }
    public void setCandidateName(String candidateName) { this.candidateName = candidateName; }

    public String getCandidateEmail() { return candidateEmail; }
    public void setCandidateEmail(String candidateEmail) { this.candidateEmail = candidateEmail; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public Integer getTotalRounds() { return totalRounds; }
    public void setTotalRounds(Integer totalRounds) { this.totalRounds = totalRounds; }

    public Integer getAnsweredRounds() { return answeredRounds; }
    public void setAnsweredRounds(Integer answeredRounds) { this.answeredRounds = answeredRounds; }

    public Integer getCurrentRound() { return currentRound; }
    public void setCurrentRound(Integer currentRound) { this.currentRound = currentRound; }

    public LocalDateTime getExpireAt() { return expireAt; }
    public void setExpireAt(LocalDateTime expireAt) { this.expireAt = expireAt; }

    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }

    public LocalDateTime getFinishedAt() { return finishedAt; }
    public void setFinishedAt(LocalDateTime finishedAt) { this.finishedAt = finishedAt; }

    public String getRoomUrl() { return roomUrl; }
    public void setRoomUrl(String roomUrl) { this.roomUrl = roomUrl; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public List<AiInterviewQaVO> getQaList() { return qaList; }
    public void setQaList(List<AiInterviewQaVO> qaList) { this.qaList = qaList; }

    public AiInterviewReportVO getReport() { return report; }
    public void setReport(AiInterviewReportVO report) { this.report = report; }
}
