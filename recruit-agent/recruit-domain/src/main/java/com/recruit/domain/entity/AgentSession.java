package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_recruit_agent_session")
public class AgentSession {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String sessionNo;
    private Long userId;
    private String title;
    private String contextJson;
    private Integer tokenUsed;
    private LocalDateTime lastActiveTime;
    private String status;
    private LocalDateTime createTime;
}
