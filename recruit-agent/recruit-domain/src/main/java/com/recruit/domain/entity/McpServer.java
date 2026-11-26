package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("t_recruit_mcp_server")
public class McpServer {
    @TableId(type = IdType.AUTO)
    private Long id;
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
    private String protocolVersion;
    private String delFlag;
}
