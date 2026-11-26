package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_recruit_mail_account")
public class MailAccount {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String accountEmail;
    private String displayName;
    private Long ownerUserId;
    private Long deptId;
    private String authType;
    private String imapHost;
    private Integer imapPort;
    private String imapSsl;
    private String folder;
    private String passwordEnc;
    private String oauthProvider;
    private String oauthTokenEnc;
    private LocalDateTime oauthExpireTime;
    private Long lastUid;
    private Long uidValidity;
    private LocalDateTime lastSyncTime;
    private String lastSyncStatus;
    private String lastError;
    private String status;
    private String consentVersion;
    private LocalDateTime consentTime;
    private String consentIp;
    private String delFlag;
    private Long deletedSeq;
}
