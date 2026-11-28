package com.recruit.interview.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.recruit.interview.entity.InterviewOperationLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * 面试邀约操作日志 Mapper。
 */
@Mapper
public interface InterviewOperationLogMapper extends BaseMapper<InterviewOperationLog> {
}
