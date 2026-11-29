package com.recruit.personaltool.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 个人工具调用日志，对应表 personal_tool_call_log。
 * <p>
 * 由统一调度层异步写入（单线程 + 有界队列，队列满直接丢弃），
 * 绝不允许日志写库拖慢或阻断工具调用。
 */
@TableName("personal_tool_call_log")
public class PersonalToolCallLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 调用人 user_id */
    private Long userId;

    /** 个人工具 id */
    private Long toolId;

    /** 工具编码 */
    private String toolCode;

    /** 工具类型：HTTP / MCP / FUNCTION */
    private String toolType;

    /** 是否成功：1 成功 0 失败 */
    private Integer success;

    /** 耗时（毫秒） */
    private Long elapsedMs;

    /** 请求参数摘要（截断后保存，避免日志过大） */
    private String requestSummary;

    /** 响应结果摘要（截断后保存） */
    private String responseSummary;

    /** 失败原因（截断后保存） */
    private String errorMessage;

    /** 关联会话 id（Agent 调用时记录） */
    private Long sessionId;

    /** 调用时间 */
    private LocalDateTime createTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public Long getToolId() { return toolId; }
    public void setToolId(Long toolId) { this.toolId = toolId; }

    public String getToolCode() { return toolCode; }
    public void setToolCode(String toolCode) { this.toolCode = toolCode; }

    public String getToolType() { return toolType; }
    public void setToolType(String toolType) { this.toolType = toolType; }

    public Integer getSuccess() { return success; }
    public void setSuccess(Integer success) { this.success = success; }

    public Long getElapsedMs() { return elapsedMs; }
    public void setElapsedMs(Long elapsedMs) { this.elapsedMs = elapsedMs; }

    public String getRequestSummary() { return requestSummary; }
    public void setRequestSummary(String requestSummary) { this.requestSummary = requestSummary; }

    public String getResponseSummary() { return responseSummary; }
    public void setResponseSummary(String responseSummary) { this.responseSummary = responseSummary; }

    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }

    public Long getSessionId() { return sessionId; }
    public void setSessionId(Long sessionId) { this.sessionId = sessionId; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
}
