package com.recruit.interview.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.recruit.interview.entity.InterviewReminderTask;
import org.apache.ibatis.annotations.Mapper;

/**
 * 面试会议创建/提醒定时任务 Mapper。
 */
@Mapper
public interface InterviewReminderTaskMapper extends BaseMapper<InterviewReminderTask> {
}
