package com.recruit.category.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.recruit.category.entity.SysCategory;
import org.apache.ibatis.annotations.Select;

public interface SysCategoryMapper extends BaseMapper<SysCategory> {

    /** 统计 llm_model_config 表中引用该分类的模型数量（用于删除前校验） */
    @Select("SELECT COUNT(*) FROM llm_model_config WHERE category_id = #{categoryId}")
    Long countModelsRef(Long categoryId);
}
