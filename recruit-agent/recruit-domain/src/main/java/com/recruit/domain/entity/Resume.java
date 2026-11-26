package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_recruit_resume")
public class Resume {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private Long candidateId;
    private Long mailId;
    private Long attachmentId;
    private String sourceType;
    private Integer versionNo;
    private String isCurrent;
    private String parseStatus;
    private String name;
    private String phoneEnc;
    private String phoneMask;
    private String emailEnc;
    private String emailMask;
    private String city;
    private String jobIntention;
    private String educationJson;
    private String workJson;
    private String projectJson;
    private String skillTags;
    private String certJson;
    private String expectedSalary;
    private String confidenceJson;
    private String evidenceJson;
    private String rawText;
    private String textHash;
    private String fileHash;
    private String modelName;
    private String promptVersion;
    private LocalDateTime parseTime;
    private String errorCode;
    private String errorMsg;
    private LocalDateTime createTime;
    private String delFlag;
}
