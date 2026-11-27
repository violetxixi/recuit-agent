package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 审计日志导出记录：申请 → 审批 → 生成文件 → 7 天过期。
 */
@Data
@TableName("t_recruit_audit_export")
public class AuditExport {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private Long requesterId;
    private String requesterName;
    private String reason;
    private String filtersJson;
    private String fileName;
    private String storagePath;
    private String status;
    private Long approverId;
    private String approvalComment;
    private LocalDateTime approveTime;
    private LocalDateTime expireTime;
    private LocalDateTime createTime;
}
