package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_recruit_user")
public class User {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String username;
    private String nickname;
    private String passwordHash;
    private String mobileEnc;
    private String mobileMask;
    private String emailEnc;
    private String emailMask;
    private Long deptId;
    private String status;
    private LocalDateTime lastLoginTime;
    private String lastLoginIp;
    private String delFlag;
}
