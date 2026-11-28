package com.recruit.llm.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 用户级激活模型，对应表 user_active_model。
 * <p>
 * 每个用户各自记录"我当前正在用的模型"，互不影响：
 * - 用户激活共享模型只影响自己，不会改变其他用户的激活模型；
 * - 用户激活自己的私有模型也只影响自己；
 * - 用户没有记录时，回退到 llm_model_config 中 is_active=1 的系统默认共享模型。
 */
@TableName("user_active_model")
public class UserActiveModel {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 用户 id */
    private Long userId;

    /** 激活的模型配置 id（llm_model_config.id） */
    private Long modelConfigId;

    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public Long getModelConfigId() { return modelConfigId; }
    public void setModelConfigId(Long modelConfigId) { this.modelConfigId = modelConfigId; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
