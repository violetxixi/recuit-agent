package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * MCP Server 注册信息。
 */
@Data
@TableName("t_recruit_mcp_server")
public class McpServer {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String serverCode;
    private String serverName;
    private String transport;
    private String endpoint;
    private String authType;
    private String credentialEnc;
    private Integer timeoutMs;
    private Integer retryMax;
    private String egressAllowlist;
    private String healthStatus;
    private String status;
    private LocalDateTime lastCheckTime;
    private String protocolVersion;
    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;
    private String delFlag;
    private Long deletedSeq;
}
