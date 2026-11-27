package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("t_recruit_blacklist")
public class Blacklist {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long candidateId;
    private String emailHash;
    private String emailMask;
    private String phoneHash;
    private String phoneMask;
    private String source;
    private String reason;
    private String status;
    private Long releaseBy;
    private java.time.LocalDateTime releaseTime;
    private String releaseReason;
}
