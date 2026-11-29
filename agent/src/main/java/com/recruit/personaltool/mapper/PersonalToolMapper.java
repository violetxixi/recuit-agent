package com.recruit.personaltool.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.recruit.personaltool.entity.PersonalTool;

/**
 * 个人工具 Mapper。
 * <p>
 * 只使用 MyBatis-Plus 通用 CRUD；用户隔离、类型筛选等条件统一在 Service 层
 * 用 {@code QueryWrapper} 字符串列名拼装，便于单元测试。
 */
public interface PersonalToolMapper extends BaseMapper<PersonalTool> {
}
