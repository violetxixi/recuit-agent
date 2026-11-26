package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("t_recruit_candidate")
public class Candidate {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String name;
    private String phoneEnc;
    private String phoneMask;
    private String phoneHash;
    private String emailEnc;
    private String emailMask;
    private String emailHash;
    private String gender;
    private String city;
    private String currentCompany;
    private String currentTitle;
    private BigDecimal yearsOfExperience;
    private String highestDegree;
    private String school;
    private String major;
    private String skillTags;
    private String jobIntention;
    private String expectedSalary;
    private String resumeSource;
    private Long ownerUserId;
    private Long deptId;
    private String status;
    private String dedupeKey;
    private Long mergedToId;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private String delFlag;
}
