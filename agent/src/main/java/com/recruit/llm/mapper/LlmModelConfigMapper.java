package com.recruit.llm.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.recruit.llm.entity.LlmModelConfig;
import org.apache.ibatis.annotations.Mapper;

/**
 * 模型配置 Mapper，继承 MyBatis-Plus BaseMapper 获得基础 CRUD。
 */
@Mapper
public interface LlmModelConfigMapper extends BaseMapper<LlmModelConfig> {
}
