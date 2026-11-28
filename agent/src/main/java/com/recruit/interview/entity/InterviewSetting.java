package com.recruit.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 用户面试邀约设置，对应表 interview_setting（user_id 唯一）。
 * <p>
 * 覆盖系统默认配置：未配置时使用 {@link com.recruit.interview.config.InterviewProperties} 的默认值，
 * 已配置时以本表为准。
 */
@TableName("interview_setting")
public class InterviewSetting {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属用户 */
    private Long userId;

    /** 是否开启自动邀约：1 开，0 关 */
    private Integer autoInviteEnabled;

    /** 自动邀约触发分数线（0-100） */
    private Integer scoreThreshold;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public Integer getAutoInviteEnabled() { return autoInviteEnabled; }
    public void setAutoInviteEnabled(Integer autoInviteEnabled) { this.autoInviteEnabled = autoInviteEnabled; }

    public Integer getScoreThreshold() { return scoreThreshold; }
    public void setScoreThreshold(Integer scoreThreshold) { this.scoreThreshold = scoreThreshold; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
