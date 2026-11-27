package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

@Data
@TableName("t_recruit_jd_setting")
public class JdSetting {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long jobId;
    private Long ownerUserId;
    private Long deptId;
    private Integer recommendScore;
    private Integer holdScore;
    private String degreeRequired;
    private BigDecimal minYears;
    private String cityRequired;
    private String skillsRequired;
    private String hardFilterEnabled;
    private Long defaultTemplateId;
    private String enabled;
    private Integer version;
    private String delFlag;
}
