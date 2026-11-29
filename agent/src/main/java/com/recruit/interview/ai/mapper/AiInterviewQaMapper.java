package com.recruit.interview.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.recruit.interview.ai.entity.AiInterviewQa;
import org.apache.ibatis.annotations.Mapper;

/**
 * AI 面试逐轮问答 Mapper。
 */
@Mapper
public interface AiInterviewQaMapper extends BaseMapper<AiInterviewQa> {
}
