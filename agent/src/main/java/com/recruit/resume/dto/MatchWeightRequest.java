package com.recruit.resume.dto;

/**
 * 匹配权重请求/展示对象。
 * <p>
 * 五个权重为非负整数。计算总分时按 sum(维度分 × 权重) / sum(权重) 归一化，
 * 不要求权重之和正好为 100，但至少一个权重要大于 0。
 */
public class MatchWeightRequest {

    private Integer educationWeight;
    private Integer experienceWeight;
    private Integer skillWeight;
    private Integer dutyWeight;
    private Integer requirementWeight;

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
}
