package com.recruit.eval.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 工具调用日志（评测数据源），对应表 tool_call_log。
 * <p>
 * 每次 Agent 工具调用都会异步写一条：工具名、用户、本轮输入、是否写操作、成功与否、耗时。
 * 人工标注字段（expected_tool / annotated / is_correct）用于计算"工具选择准确率"，
 * 是 P3 评测治理的核心数据。
 */
@TableName("tool_call_log")
public class ToolCallLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 调用用户（数据隔离维度） */
    private Long userId;

    /** 所属会话 id：聊天页执行轨迹按此归集；历史数据可能为空 */
    private Long sessionId;

    /** 工具编码（与 @Tool(name) 一致） */
    private String toolCode;

    /** 本轮用户输入（截断至 500 字，便于人工判断"该调哪个工具"） */
    private String queryText;

    /** 1=写操作，0=只读 */
    private Integer writeOperation;

    /** 1=执行成功，0=失败（超时/业务失败/异常） */
    private Integer success;

    /** 执行耗时（毫秒） */
    private Long elapsedMs;

    /** 人工标注的期望工具；为空表示未标注 */
    private String expectedTool;

    /** 1=已人工标注，0=未标注 */
    private Integer annotated;

    /** 1=实际选择正确，0=选择错误；仅已标注时有值 */
    private Integer isCorrect;

    /** 标注时间 */
    private LocalDateTime annotateTime;

    private LocalDateTime createTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public Long getSessionId() { return sessionId; }
    public void setSessionId(Long sessionId) { this.sessionId = sessionId; }

    public String getToolCode() { return toolCode; }
    public void setToolCode(String toolCode) { this.toolCode = toolCode; }

    public String getQueryText() { return queryText; }
    public void setQueryText(String queryText) { this.queryText = queryText; }

    public Integer getWriteOperation() { return writeOperation; }
    public void setWriteOperation(Integer writeOperation) { this.writeOperation = writeOperation; }

    public Integer getSuccess() { return success; }
    public void setSuccess(Integer success) { this.success = success; }

    public Long getElapsedMs() { return elapsedMs; }
    public void setElapsedMs(Long elapsedMs) { this.elapsedMs = elapsedMs; }

    public String getExpectedTool() { return expectedTool; }
    public void setExpectedTool(String expectedTool) { this.expectedTool = expectedTool; }

    public Integer getAnnotated() { return annotated; }
    public void setAnnotated(Integer annotated) { this.annotated = annotated; }

    public Integer getIsCorrect() { return isCorrect; }
    public void setIsCorrect(Integer isCorrect) { this.isCorrect = isCorrect; }

    public LocalDateTime getAnnotateTime() { return annotateTime; }
    public void setAnnotateTime(LocalDateTime annotateTime) { this.annotateTime = annotateTime; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
}
