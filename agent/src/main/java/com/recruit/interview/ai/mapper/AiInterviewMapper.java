package com.recruit.interview.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.recruit.interview.ai.entity.AiInterview;
import org.apache.ibatis.annotations.Mapper;

/**
 * AI 面试场次 Mapper。
 */
@Mapper
public interface AiInterviewMapper extends BaseMapper<AiInterview> {
}
