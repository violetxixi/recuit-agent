package com.recruit.resume.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 用户自定义匹配权重，对应表 match_weight。
 * <p>
 * 每个用户一份配置（user_id 唯一）。五个权重为非负整数，计算总分时按
 * sum(维度分 × 权重) / sum(权重) 归一化，因此不强制权重之和等于 100，
 * 只要至少一个维度权重大于 0 即可。
 */
@TableName("match_weight")
public class MatchWeight {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属用户 */
    private Long userId;

    /** 学历权重 */
    private Integer educationWeight;

    /** 工作经验权重 */
    private Integer experienceWeight;

    /** 核心技能权重 */
    private Integer skillWeight;

    /** 岗位职责权重 */
    private Integer dutyWeight;

    /** 任职要求权重 */
    private Integer requirementWeight;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public Integer getEducationWeight() { return educationWeight; }
    public void setEducationWeight(Integer educationWeight) { this.educationWeight = educationWeight; }

    public Integer getExperienceWeight() { return experienceWeight; }
    public void setExperienceWeight(Integer experienceWeight) { this.experienceWeight = experienceWeight; }

    public Integer getSkillWeight() { return skillWeight; }
    public void setSkillWeight(Integer skillWeight) { this.skillWeight = skillWeight; }

    public Integer getDutyWeight() { return dutyWeight; }
    public void setDutyWeight(Integer dutyWeight) { this.dutyWeight = dutyWeight; }

    public Integer getRequirementWeight() { return requirementWeight; }
    public void setRequirementWeight(Integer requirementWeight) { this.requirementWeight = requirementWeight; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
