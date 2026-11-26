package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_recruit_agent_message")
public class AgentMessage {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private Long sessionId;
    private Integer seqNo;
    private String role;
    private String content;
    private String cardType;
    private String cardJson;
    private Long toolInvocationId;
    private Integer tokenUsage;
    private LocalDateTime createTime;
}
