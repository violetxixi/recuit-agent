package com.recruit.task.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.recruit.task.entity.AsyncTask;
import org.apache.ibatis.annotations.Mapper;

/** 异步任务 Mapper */
@Mapper
public interface AsyncTaskMapper extends BaseMapper<AsyncTask> {
}
