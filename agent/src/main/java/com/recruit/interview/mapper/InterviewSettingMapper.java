package com.recruit.interview.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.recruit.interview.entity.InterviewSetting;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户面试邀约设置 Mapper。
 */
@Mapper
public interface InterviewSettingMapper extends BaseMapper<InterviewSetting> {
}
