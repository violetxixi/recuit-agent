package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_recruit_tool_invocation")
public class ToolInvocation {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private Long sessionId;
    private String toolCode;
    private Integer toolVersion;
    private String riskLevel;
    private Long invokerId;
    private String idempotencyKey;
    private String paramsMasked;
    private String paramsHash;
    private String resultSummary;
    private Integer resultSize;
    private String status;
    private Long approverId;
    private Integer approvalCount;
    private LocalDateTime approvalDeadline;
    private LocalDateTime approvalTime;
    private String approvalComment;
    private String errorCode;
    private String errorMsg;
    private Integer elapsedMs;
    private String traceId;
    private LocalDateTime createTime;
}
