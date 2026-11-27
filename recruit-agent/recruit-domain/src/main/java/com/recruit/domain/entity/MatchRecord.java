package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("t_recruit_match")
public class MatchRecord {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private Long resumeId;
    private Long candidateId;
    private Long jobId;
    private Integer jdVersion;
    private BigDecimal matchScore;
    private String aiConclusion;
    private String dimensionJson;
    private String evidenceJson;
    private String strengthsJson;
    private String gapsJson;
    private String decision;
    private String decisionReason;
    private String overrideFlag;
    private Long decisionBy;
    private LocalDateTime decisionTime;
    private String modelName;
    private String promptVersion;
    private String inputHash;
    private String degraded;
    private Integer elapsedMs;
    private Integer tokenUsage;
    private Integer version;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private String delFlag;
}
