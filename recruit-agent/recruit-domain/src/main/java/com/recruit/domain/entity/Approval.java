package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 统一审批中心单据：邀约审批与高风险工具调用共用。
 */
@Data
@TableName("t_recruit_approval")
public class Approval {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String approvalNo;
    private String bizType;
    private Long bizId;
    private String title;
    private String riskLevel;
    private String approvalMode;
    private Integer requiredCount;
    private Integer approvedCount;
    private String status;
    private Long applicantId;
    private String approverIds;
    private String lastComment;
    private LocalDateTime expireTime;
    private LocalDateTime finishTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
