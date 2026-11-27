package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("t_recruit_invitation_template")
public class InvitationTemplate {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String templateCode;
    private String templateName;
    private String subjectTpl;
    private String bodyTpl;
    private String variablesJson;
    private String channel;
    private String isDefault;
    private String status;
    private Integer version;
    private String delFlag;
    private Long deletedSeq;
}
