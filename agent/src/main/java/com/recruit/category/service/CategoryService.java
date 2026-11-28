package com.recruit.category.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.recruit.category.dto.CategorySaveRequest;
import com.recruit.category.entity.SysCategory;
import com.recruit.category.mapper.SysCategoryMapper;
import com.recruit.common.BusinessException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class CategoryService {

    private final SysCategoryMapper mapper;

    public CategoryService(SysCategoryMapper mapper) {
        this.mapper = mapper;
    }

    /** 列表按 sort asc */
    public List<SysCategory> list() {
        QueryWrapper<SysCategory> w = new QueryWrapper<>();
        w.orderByAsc("sort").orderByAsc("id");
        return mapper.selectList(w);
    }

    public SysCategory create(CategorySaveRequest req) {
        ensureNameUnique(req.getName(), null);
        SysCategory c = new SysCategory();
        c.setName(req.getName());
        c.setSort(req.getSort() != null ? req.getSort() : 0);
        c.setDescription(req.getDescription());
        LocalDateTime now = LocalDateTime.now();
        c.setCreateTime(now);
        c.setUpdateTime(now);
        mapper.insert(c);
        return c;
    }

    public SysCategory update(Long id, CategorySaveRequest req) {
        SysCategory existing = requireExists(id);
        ensureNameUnique(req.getName(), id);
        existing.setName(req.getName());
        if (req.getSort() != null) existing.setSort(req.getSort());
        existing.setDescription(req.getDescription());
        existing.setUpdateTime(LocalDateTime.now());
        mapper.updateById(existing);
        return existing;
    }

    public void delete(Long id) {
        SysCategory existing = requireExists(id);
        Long refCount = mapper.countModelsRef(id);
        if (refCount != null && refCount > 0) {
            throw new BusinessException("该分类已被模型引用，无法删除（引用数: " + refCount + "）");
        }
        mapper.deleteById(id);
    }

    public SysCategory getById(Long id) {
        return requireExists(id);
    }

    private SysCategory requireExists(Long id) {
        SysCategory c = mapper.selectById(id);
        if (c == null) throw new BusinessException("分类不存在");
        return c;
    }

    private void ensureNameUnique(String name, Long excludeId) {
        QueryWrapper<SysCategory> w = new QueryWrapper<>();
        w.eq("name", name);
        if (excludeId != null) w.ne("id", excludeId);
        Long count = mapper.selectCount(w);
        if (count != null && count > 0) throw new BusinessException("分类名称已存在");
    }
}
