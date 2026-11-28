package com.recruit.llm.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.recruit.llm.entity.UserActiveModel;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户级激活模型 Mapper，继承 MyBatis-Plus BaseMapper 获得基础 CRUD。
 */
@Mapper
public interface UserActiveModelMapper extends BaseMapper<UserActiveModel> {
}
