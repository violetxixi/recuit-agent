package com.recruit.interview.ai.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 候选人端 AI 面试状态视图对象（免登录，仅凭 token 访问）。
 * <p>
 * 刻意不返回候选人邮箱、简历正文、岗位正文等招聘方内部数据，
 * 只暴露面试进行所需的最小信息：身份称呼、岗位名称、进度、当前问题、历史问答与报告。
 */
public class AiInterviewPublicVO {

    /** 候选人称呼（姓名或「候选人」） */
    private String candidateName;

    /** 岗位名称 */
    private String jdTitle;

    /** CREATED / IN_PROGRESS / COMPLETED / CANCELLED / EXPIRED */
    private String status;

    /** 固定提问轮数 */
    private Integer totalRounds;

    /** 已完成作答轮数 */
    private Integer answeredRounds;

    /** 当前轮次（0 表示尚未开始） */
    private Integer currentRound;

    /** 当前待回答的问题（仅 IN_PROGRESS 且有未作答问题时返回） */
    private String currentQuestion;

    /** 链接失效时间 */
    private LocalDateTime expireAt;

    /** 开始时间 */
    private LocalDateTime startedAt;

    /** 结束时间 */
    private LocalDateTime finishedAt;

    /** 历史问答（含当前未作答的问题，answer 为空） */
    private List<AiInterviewQaVO> qaList;

    /** 评分报告（仅 COMPLETED 时有值） */
    private AiInterviewReportVO report;

    public String getCandidateName() { return candidateName; }
    public void setCandidateName(String candidateName) { this.candidateName = candidateName; }

    public String getJdTitle() { return jdTitle; }
    public void setJdTitle(String jdTitle) { this.jdTitle = jdTitle; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public Integer getTotalRounds() { return totalRounds; }
    public void setTotalRounds(Integer totalRounds) { this.totalRounds = totalRounds; }

    public Integer getAnsweredRounds() { return answeredRounds; }
    public void setAnsweredRounds(Integer answeredRounds) { this.answeredRounds = answeredRounds; }

    public Integer getCurrentRound() { return currentRound; }
    public void setCurrentRound(Integer currentRound) { this.currentRound = currentRound; }

    public String getCurrentQuestion() { return currentQuestion; }
    public void setCurrentQuestion(String currentQuestion) { this.currentQuestion = currentQuestion; }

    public LocalDateTime getExpireAt() { return expireAt; }
    public void setExpireAt(LocalDateTime expireAt) { this.expireAt = expireAt; }

    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }

    public LocalDateTime getFinishedAt() { return finishedAt; }
    public void setFinishedAt(LocalDateTime finishedAt) { this.finishedAt = finishedAt; }

    public List<AiInterviewQaVO> getQaList() { return qaList; }
    public void setQaList(List<AiInterviewQaVO> qaList) { this.qaList = qaList; }

    public AiInterviewReportVO getReport() { return report; }
    public void setReport(AiInterviewReportVO report) { this.report = report; }
}
