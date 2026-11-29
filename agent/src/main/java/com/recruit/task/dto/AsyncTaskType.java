package com.recruit.task.dto;

/** 异步任务类型枚举 */
public enum AsyncTaskType {
    /** 邮件同步（目标邮箱 id 作为 bizId） */
    MAIL_SYNC,
    /** 简历重新解析（简历 id 作为 bizId） */
    RESUME_REPARSE,
    /** 批量简历-岗位匹配（岗位 id 作为 bizId） */
    MATCH_RUN
}
