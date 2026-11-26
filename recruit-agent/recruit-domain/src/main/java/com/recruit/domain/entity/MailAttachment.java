package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_recruit_mail_attachment")
public class MailAttachment {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long mailId;
    private String fileName;
    private String fileExt;
    private String mimeType;
    private Long fileSize;
    private String sha256;
    private String storageType;
    private String storagePath;
    private String isPrimaryResume;
    private String parseStatus;
    private String errorMsg;
    private LocalDateTime createTime;
    private String delFlag;
}
