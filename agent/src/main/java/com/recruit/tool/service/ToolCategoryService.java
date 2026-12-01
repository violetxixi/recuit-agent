package com.recruit.tool.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.recruit.common.BusinessException;
import com.recruit.tool.dto.AgentToolSaveRequest;
import com.recruit.tool.dto.AgentToolView;
import com.recruit.tool.dto.ToolCategoryNode;
import com.recruit.tool.dto.ToolCategorySaveRequest;
import com.recruit.tool.entity.AgentTool;
import com.recruit.tool.entity.ToolCategory;
import com.recruit.tool.mapper.AgentToolMapper;
import com.recruit.tool.mapper.ToolCategoryMapper;
import com.recruit.tool.support.DbToolSwitch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Agent 工具分类体系服务。
 * <p>
 * 统一规范：
 * <ul>
 *   <li>分类编码 code：大写字母开头 + 大写字母/数字/下划线（如 MAIL / MAIL_QUERY），全局唯一；</li>
 *   <li>层级结构：parentId 自关联，任意层级；展示时按 sort 升序递归组装；</li>
 *   <li>工具归属：agent_tool.category_id 指向分类，toolCode 与 @Tool 方法名一致；</li>
 *   <li>检索：树形接口直接携带每个分类下的工具；列表接口支持按分类（含子分类）过滤与关键词由前端过滤。</li>
 * </ul>
 * 写操作仅 ROOT（由 Controller 统一校验），读操作所有登录用户可用。
 */
@Service
public class ToolCategoryService {

    private static final Logger log = LoggerFactory.getLogger(ToolCategoryService.class);
    /** 父子链遍历保护上限，防止脏数据造成死循环 */
    private static final int MAX_TREE_DEPTH = 32;

    private final ToolCategoryMapper categoryMapper;
    private final AgentToolMapper toolMapper;
    private final DbToolSwitch toolSwitch;

    public ToolCategoryService(ToolCategoryMapper categoryMapper, AgentToolMapper toolMapper,
                               DbToolSwitch toolSwitch) {
        this.categoryMapper = categoryMapper;
        this.toolMapper = toolMapper;
        this.toolSwitch = toolSwitch;
    }

    // ==================== 查询 ====================

    /** 分类树（含各分类下工具），按 sort 升序 */
    public List<ToolCategoryNode> tree() {
        List<ToolCategory> categories = categoryMapper.selectList(new QueryWrapper<ToolCategory>()
                .orderByAsc("sort").orderByAsc("id"));
        List<AgentTool> tools = toolMapper.selectList(new QueryWrapper<AgentTool>()
                .orderByAsc("sort").orderByAsc("id"));

        Map<Long, ToolCategoryNode> nodeMap = new LinkedHashMap<>();
        for (ToolCategory category : categories) {
            nodeMap.put(category.getId(), new ToolCategoryNode(category.getId(), category.getParentId(),
                    category.getCode(), category.getName(), category.getSort(), category.getDescription()));
        }
        for (AgentTool tool : tools) {
            ToolCategoryNode node = tool.getCategoryId() == null ? null : nodeMap.get(tool.getCategoryId());
            if (node != null) {
                node.getTools().add(toView(tool, node.getName()));
            }
        }

        List<ToolCategoryNode> roots = new ArrayList<>();
        for (ToolCategoryNode node : nodeMap.values()) {
            ToolCategoryNode parent = node.getParentId() == null ? null : nodeMap.get(node.getParentId());
            if (parent == null) {
                roots.add(node);
            } else {
                parent.getChildren().add(node);
            }
        }
        return roots;
    }

    /**
     * 工具列表。
     *
     * @param categoryId  分类 id；非空时包含其所有子分类下的工具
     * @param enabledOnly 是否只返回启用工具
     */
    public List<AgentToolView> listTools(Long categoryId, Boolean enabledOnly) {
        QueryWrapper<AgentTool> wrapper = new QueryWrapper<>();
        if (categoryId != null) {
            List<Long> ids = collectSubtreeIds(categoryId);
            if (ids.isEmpty()) {
                return new ArrayList<>();
            }
            wrapper.in("category_id", ids);
        }
        if (Boolean.TRUE.equals(enabledOnly)) {
            wrapper.eq("enabled", 1);
        }
        wrapper.orderByAsc("sort").orderByAsc("id");
        List<AgentTool> tools = toolMapper.selectList(wrapper);

        Map<Long, String> categoryNames = new HashMap<>();
        for (ToolCategory category : categoryMapper.selectList(null)) {
            categoryNames.put(category.getId(), category.getName());
        }
        List<AgentToolView> views = new ArrayList<>();
        for (AgentTool tool : tools) {
            views.add(toView(tool, categoryNames.get(tool.getCategoryId())));
        }
        return views;
    }

    // ==================== 分类维护 ====================

    public ToolCategoryNode createCategory(ToolCategorySaveRequest request) {
        ensureCodeUnique(request.getCode(), null);
        ensureParentValid(request.getParentId(), null);

        LocalDateTime now = LocalDateTime.now();
        ToolCategory category = new ToolCategory();
        category.setCode(request.getCode());
        category.setName(request.getName());
        category.setParentId(request.getParentId());
        category.setSort(request.getSort() == null ? 0 : request.getSort());
        category.setDescription(request.getDescription());
        category.setCreateTime(now);
        category.setUpdateTime(now);
        categoryMapper.insert(category);
        log.info("新增工具分类 id={}, code={}", category.getId(), category.getCode());
        return new ToolCategoryNode(category.getId(), category.getParentId(), category.getCode(),
                category.getName(), category.getSort(), category.getDescription());
    }

    public ToolCategoryNode updateCategory(Long id, ToolCategorySaveRequest request) {
        ToolCategory category = requireCategory(id);
        ensureCodeUnique(request.getCode(), id);
        ensureParentValid(request.getParentId(), id);

        category.setCode(request.getCode());
        category.setName(request.getName());
        category.setParentId(request.getParentId());
        if (request.getSort() != null) {
            category.setSort(request.getSort());
        }
        category.setDescription(request.getDescription());
        category.setUpdateTime(LocalDateTime.now());
        categoryMapper.updateById(category);
        log.info("更新工具分类 id={}, code={}", id, category.getCode());
        return new ToolCategoryNode(category.getId(), category.getParentId(), category.getCode(),
                category.getName(), category.getSort(), category.getDescription());
    }

    /** 删除分类：存在子分类或工具时拒绝，避免出现游离数据 */
    public void deleteCategory(Long id) {
        requireCategory(id);
        Long childCount = categoryMapper.selectCount(new QueryWrapper<ToolCategory>().eq("parent_id", id));
        if (childCount != null && childCount > 0) {
            throw new BusinessException("该分类下存在子分类，无法删除");
        }
        Long toolCount = toolMapper.selectCount(new QueryWrapper<AgentTool>().eq("category_id", id));
        if (toolCount != null && toolCount > 0) {
            throw new BusinessException("该分类下存在工具，无法删除（工具数: " + toolCount + "）");
        }
        categoryMapper.deleteById(id);
        log.info("删除工具分类 id={}", id);
    }

    // ==================== 工具维护 ====================

    public AgentToolView createTool(AgentToolSaveRequest request) {
        ensureToolCodeUnique(request.getToolCode(), null);
        ToolCategory category = requireCategory(request.getCategoryId());

        LocalDateTime now = LocalDateTime.now();
        AgentTool tool = new AgentTool();
        tool.setToolCode(request.getToolCode());
        tool.setToolName(request.getToolName());
        tool.setCategoryId(request.getCategoryId());
        tool.setDescription(request.getDescription());
        tool.setEnabled(toEnabled(request.getEnabled()));
        tool.setSort(request.getSort() == null ? 0 : request.getSort());
        tool.setRiskLevel(normalizeRiskLevel(request.getRiskLevel()));
        tool.setWriteOperation(toFlag(request.getWriteOperation(), false));
        tool.setNeedConfirm(toFlag(request.getNeedConfirm(), false));
        tool.setTimeoutMs(request.getTimeoutMs() == null ? 10000 : request.getTimeoutMs());
        tool.setCreateTime(now);
        tool.setUpdateTime(now);
        toolMapper.insert(tool);
        toolSwitch.invalidate();
        log.info("新增 Agent 工具 id={}, code={}", tool.getId(), tool.getToolCode());
        return toView(tool, category.getName());
    }

    public AgentToolView updateTool(Long id, AgentToolSaveRequest request) {
        AgentTool tool = requireTool(id);
        ensureToolCodeUnique(request.getToolCode(), id);
        ToolCategory category = requireCategory(request.getCategoryId());

        tool.setToolCode(request.getToolCode());
        tool.setToolName(request.getToolName());
        tool.setCategoryId(request.getCategoryId());
        tool.setDescription(request.getDescription());
        if (request.getEnabled() != null) {
            tool.setEnabled(toEnabled(request.getEnabled()));
        }
        if (request.getSort() != null) {
            tool.setSort(request.getSort());
        }
        if (request.getRiskLevel() != null && !request.getRiskLevel().isBlank()) {
            tool.setRiskLevel(normalizeRiskLevel(request.getRiskLevel()));
        }
        if (request.getWriteOperation() != null) {
            tool.setWriteOperation(toFlag(request.getWriteOperation(), false));
        }
        if (request.getNeedConfirm() != null) {
            tool.setNeedConfirm(toFlag(request.getNeedConfirm(), false));
        }
        if (request.getTimeoutMs() != null) {
            tool.setTimeoutMs(request.getTimeoutMs());
        }
        tool.setUpdateTime(LocalDateTime.now());
        toolMapper.updateById(tool);
        toolSwitch.invalidate();
        log.info("更新 Agent 工具 id={}, code={}", id, tool.getToolCode());
        return toView(tool, category.getName());
    }

    public void deleteTool(Long id) {
        requireTool(id);
        toolMapper.deleteById(id);
        toolSwitch.invalidate();
        log.info("删除 Agent 工具 id={}", id);
    }

    // ==================== 私有辅助 ====================

    private ToolCategory requireCategory(Long id) {
        ToolCategory category = categoryMapper.selectById(id);
        if (category == null) {
            throw new BusinessException("工具分类不存在，id=" + id);
        }
        return category;
    }

    private AgentTool requireTool(Long id) {
        AgentTool tool = toolMapper.selectById(id);
        if (tool == null) {
            throw new BusinessException("工具不存在，id=" + id);
        }
        return tool;
    }

    private void ensureCodeUnique(String code, Long excludeId) {
        QueryWrapper<ToolCategory> wrapper = new QueryWrapper<>();
        wrapper.eq("code", code);
        if (excludeId != null) {
            wrapper.ne("id", excludeId);
        }
        Long count = categoryMapper.selectCount(wrapper);
        if (count != null && count > 0) {
            throw new BusinessException("分类编码已存在：" + code);
        }
    }

    private void ensureToolCodeUnique(String toolCode, Long excludeId) {
        QueryWrapper<AgentTool> wrapper = new QueryWrapper<>();
        wrapper.eq("tool_code", toolCode);
        if (excludeId != null) {
            wrapper.ne("id", excludeId);
        }
        Long count = toolMapper.selectCount(wrapper);
        if (count != null && count > 0) {
            throw new BusinessException("工具编码已存在：" + toolCode);
        }
    }

    /** 父分类校验：不能选自己、父分类必须存在、不能把分类挂到自己的子孙下（成环） */
    private void ensureParentValid(Long parentId, Long selfId) {
        if (parentId == null) {
            return;
        }
        if (selfId != null && selfId.equals(parentId)) {
            throw new BusinessException("父分类不能是自身");
        }
        requireCategory(parentId);
        if (selfId != null && isDescendant(parentId, selfId)) {
            throw new BusinessException("不能把分类移动到自己的子分类下");
        }
    }

    /** 从 candidateParentId 向上找，是否经过 selfId（用于环检测） */
    private boolean isDescendant(Long candidateParentId, Long selfId) {
        Long cursor = candidateParentId;
        int depth = 0;
        while (cursor != null && depth++ < MAX_TREE_DEPTH) {
            if (cursor.equals(selfId)) {
                return true;
            }
            ToolCategory parent = categoryMapper.selectById(cursor);
            if (parent == null) {
                return false;
            }
            cursor = parent.getParentId();
        }
        return false;
    }

    /** 收集分类自身 + 所有子孙分类 id（用于按分类检索工具） */
    private List<Long> collectSubtreeIds(Long rootId) {
        List<ToolCategory> all = categoryMapper.selectList(null);
        Map<Long, List<Long>> childrenMap = new HashMap<>();
        boolean rootExists = false;
        for (ToolCategory category : all) {
            if (category.getParentId() != null) {
                childrenMap.computeIfAbsent(category.getParentId(), k -> new ArrayList<>()).add(category.getId());
            }
            if (category.getId().equals(rootId)) {
                rootExists = true;
            }
        }
        List<Long> result = new ArrayList<>();
        if (!rootExists) {
            return result;
        }
        List<Long> queue = new ArrayList<>();
        queue.add(rootId);
        while (!queue.isEmpty()) {
            Long current = queue.remove(0);
            if (result.contains(current)) {
                continue; // 防御脏数据成环
            }
            result.add(current);
            List<Long> children = childrenMap.get(current);
            if (children != null) {
                queue.addAll(children);
            }
        }
        return result;
    }

    private AgentToolView toView(AgentTool tool, String categoryName) {
        AgentToolView view = new AgentToolView();
        view.setId(tool.getId());
        view.setToolCode(tool.getToolCode());
        view.setToolName(tool.getToolName());
        view.setCategoryId(tool.getCategoryId());
        view.setCategoryName(categoryName);
        view.setDescription(tool.getDescription());
        view.setEnabled(tool.getEnabled());
        view.setSort(tool.getSort());
        view.setRiskLevel(tool.getRiskLevel());
        view.setWriteOperation(tool.getWriteOperation());
        view.setNeedConfirm(tool.getNeedConfirm());
        view.setTimeoutMs(tool.getTimeoutMs());
        return view;
    }

    private Integer toEnabled(Boolean enabled) {
        return Boolean.FALSE.equals(enabled) ? 0 : 1;
    }

    private String normalizeRiskLevel(String riskLevel) {
        return riskLevel == null || riskLevel.isBlank() ? "L0" : riskLevel.trim().toUpperCase();
    }

    private Integer toFlag(Boolean value, boolean defaultValue) {
        boolean flag = value == null ? defaultValue : value;
        return flag ? 1 : 0;
    }
}
