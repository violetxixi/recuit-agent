package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_recruit_task")
public class Task {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String taskNo;
    private String taskType;
    private String bizType;
    private Long bizId;
    private String status;
    private Integer progress;
    private Integer retryCount;
    private Integer maxRetry;
    private String idempotencyKey;
    private String payloadJson;
    private String errorCode;
    private String errorMsg;
    private String traceId;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private Long createBy;
    private LocalDateTime createTime;
}
