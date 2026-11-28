package com.recruit.interview.dto;

import java.time.LocalDateTime;

/**
 * 面试邀约操作日志返回结构。
 */
public class InterviewLogVO {

    private Long id;

    /** 动作编码 */
    private String action;

    /** 操作详情 */
    private String detail;

    private LocalDateTime createTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }

    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
}
