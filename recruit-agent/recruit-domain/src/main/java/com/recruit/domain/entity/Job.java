package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_recruit_job")
public class Job {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String jobCode;
    private String title;
    private Long deptId;
    private String city;
    private String jobType;
    private String jdText;
    private String jdHtml;
    private String requirementsJson;
    private Integer headcount;
    private Long ownerUserId;
    private String status;
    private Integer version;
    private LocalDateTime publishTime;
    private LocalDateTime closeTime;
    private String delFlag;
}
