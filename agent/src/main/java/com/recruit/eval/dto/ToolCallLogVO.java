package com.recruit.eval.dto;

import com.recruit.eval.entity.ToolCallLog;

import java.time.LocalDateTime;

/**
 * 工具调用日志展示对象（评测样本）。
 */
public class ToolCallLogVO {

    private Long id;
    private Long sessionId;
    private String toolCode;
    private String queryText;
    private Boolean writeOperation;
    private Boolean success;
    private Long elapsedMs;
    private String expectedTool;
    private Boolean annotated;
    private Boolean correct;
    private LocalDateTime annotateTime;
    private LocalDateTime createTime;

    /** 实体转 VO */
    public static ToolCallLogVO from(ToolCallLog log) {
        ToolCallLogVO vo = new ToolCallLogVO();
        vo.id = log.getId();
        vo.sessionId = log.getSessionId();
        vo.toolCode = log.getToolCode();
        vo.queryText = log.getQueryText();
        vo.writeOperation = Integer.valueOf(1).equals(log.getWriteOperation());
        vo.success = Integer.valueOf(1).equals(log.getSuccess());
        vo.elapsedMs = log.getElapsedMs();
        vo.expectedTool = log.getExpectedTool();
        vo.annotated = Integer.valueOf(1).equals(log.getAnnotated());
        vo.correct = log.getIsCorrect() == null ? null : Integer.valueOf(1).equals(log.getIsCorrect());
        vo.annotateTime = log.getAnnotateTime();
        vo.createTime = log.getCreateTime();
        return vo;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getSessionId() { return sessionId; }
    public void setSessionId(Long sessionId) { this.sessionId = sessionId; }

    public String getToolCode() { return toolCode; }
    public void setToolCode(String toolCode) { this.toolCode = toolCode; }

    public String getQueryText() { return queryText; }
    public void setQueryText(String queryText) { this.queryText = queryText; }

    public Boolean getWriteOperation() { return writeOperation; }
    public void setWriteOperation(Boolean writeOperation) { this.writeOperation = writeOperation; }

    public Boolean getSuccess() { return success; }
    public void setSuccess(Boolean success) { this.success = success; }

    public Long getElapsedMs() { return elapsedMs; }
    public void setElapsedMs(Long elapsedMs) { this.elapsedMs = elapsedMs; }

    public String getExpectedTool() { return expectedTool; }
    public void setExpectedTool(String expectedTool) { this.expectedTool = expectedTool; }

    public Boolean getAnnotated() { return annotated; }
    public void setAnnotated(Boolean annotated) { this.annotated = annotated; }

    public Boolean getCorrect() { return correct; }
    public void setCorrect(Boolean correct) { this.correct = correct; }

    public LocalDateTime getAnnotateTime() { return annotateTime; }
    public void setAnnotateTime(LocalDateTime annotateTime) { this.annotateTime = annotateTime; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
}
