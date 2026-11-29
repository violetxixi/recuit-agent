package com.recruit.memory.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.recruit.memory.entity.AgentMemory;

/**
 * Agent 记忆 Mapper。
 * <p>
 * 只使用 MyBatis-Plus 通用 CRUD（QueryWrapper/UpdateWrapper 字符串列名），
 * 复杂条件（用户隔离、类型、过期时间）统一在 Service 层拼装，便于单元测试。
 */
public interface AgentMemoryMapper extends BaseMapper<AgentMemory> {
}
