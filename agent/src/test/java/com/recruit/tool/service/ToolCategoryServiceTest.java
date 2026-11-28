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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ToolCategoryService 单元测试：树形组装、按分类（含子分类）检索、编码唯一性、
 * 删除保护、父子环检测。
 */
@ExtendWith(MockitoExtension.class)
class ToolCategoryServiceTest {

    @Mock private ToolCategoryMapper categoryMapper;
    @Mock private AgentToolMapper toolMapper;

    @InjectMocks private ToolCategoryService service;

    @Test
    void tree_buildsHierarchyAndAttachesTools() {
        ToolCategory mail = category(1L, null, "MAIL", "邮箱工具", 10);
        ToolCategory query = category(2L, 1L, "MAIL_QUERY", "邮件查询", 1);
        when(categoryMapper.selectList(any())).thenReturn(List.of(mail, query));
        when(toolMapper.selectList(any())).thenReturn(List.of(tool(10L, "listMails", "查询邮件列表", 2L)));

        List<ToolCategoryNode> roots = service.tree();

        assertThat(roots).hasSize(1);
        assertThat(roots.get(0).getCode()).isEqualTo("MAIL");
        assertThat(roots.get(0).getChildren()).hasSize(1);
        assertThat(roots.get(0).getChildren().get(0).getTools()).hasSize(1);
        assertThat(roots.get(0).getChildren().get(0).getTools().get(0).getCategoryName())
                .isEqualTo("邮件查询");
    }

    @Test
    void listTools_byParentCategory_includesDescendants() {
        ToolCategory mail = category(1L, null, "MAIL", "邮箱工具", 10);
        ToolCategory query = category(2L, 1L, "MAIL_QUERY", "邮件查询", 1);
        when(categoryMapper.selectList(any())).thenReturn(List.of(mail, query));
        when(toolMapper.selectList(any())).thenReturn(List.of(
                tool(10L, "listMails", "查询邮件列表", 2L),
                tool(11L, "markMailRead", "标记已读", 2L)));

        List<AgentToolView> tools = service.listTools(1L, true);

        assertThat(tools).extracting(AgentToolView::getToolCode)
                .containsExactly("listMails", "markMailRead");
        assertThat(tools).allSatisfy(t -> assertThat(t.getCategoryName()).isEqualTo("邮件查询"));
    }

    @Test
    void createCategory_duplicateCode_rejected() {
        when(categoryMapper.selectCount(any(QueryWrapper.class))).thenReturn(1L);

        assertThatThrownBy(() -> service.createCategory(categoryRequest("MAIL")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("分类编码已存在");
        verify(categoryMapper, never()).insert(any(ToolCategory.class));
    }

    @Test
    void createCategory_success_returnsNode() {
        when(categoryMapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        when(categoryMapper.insert(any(ToolCategory.class))).thenAnswer(inv -> {
            ToolCategory c = inv.getArgument(0);
            c.setId(20L);
            return 1;
        });

        ToolCategoryNode node = service.createCategory(categoryRequest("INTERVIEW"));

        assertThat(node.getId()).isEqualTo(20L);
        assertThat(node.getCode()).isEqualTo("INTERVIEW");
    }

    @Test
    void updateCategory_parentIsSelf_rejected() {
        when(categoryMapper.selectById(1L)).thenReturn(category(1L, null, "MAIL", "邮箱工具", 10));
        when(categoryMapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);

        ToolCategorySaveRequest req = categoryRequest("MAIL");
        req.setParentId(1L);

        assertThatThrownBy(() -> service.updateCategory(1L, req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("父分类不能是自身");
    }

    @Test
    void deleteCategory_hasChildren_rejected() {
        when(categoryMapper.selectById(1L)).thenReturn(category(1L, null, "MAIL", "邮箱工具", 10));
        when(categoryMapper.selectCount(any(QueryWrapper.class))).thenReturn(1L);

        assertThatThrownBy(() -> service.deleteCategory(1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("子分类");
    }

    @Test
    void deleteCategory_hasTools_rejected() {
        when(categoryMapper.selectById(2L)).thenReturn(category(2L, 1L, "MAIL_QUERY", "邮件查询", 1));
        // 先查子分类=0，再查工具=1
        when(categoryMapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        when(toolMapper.selectCount(any(QueryWrapper.class))).thenReturn(1L);

        assertThatThrownBy(() -> service.deleteCategory(2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("工具");
        verify(toolMapper).selectCount(any(QueryWrapper.class));
    }

    @Test
    void createTool_duplicateCode_rejected() {
        when(toolMapper.selectCount(any(QueryWrapper.class))).thenReturn(1L);

        AgentToolSaveRequest req = new AgentToolSaveRequest();
        req.setToolCode("listMails");
        req.setToolName("查询邮件列表");
        req.setCategoryId(2L);

        assertThatThrownBy(() -> service.createTool(req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("工具编码已存在");
    }

    private ToolCategory category(Long id, Long parentId, String code, String name, int sort) {
        ToolCategory category = new ToolCategory();
        category.setId(id);
        category.setParentId(parentId);
        category.setCode(code);
        category.setName(name);
        category.setSort(sort);
        return category;
    }

    private AgentTool tool(Long id, String code, String name, Long categoryId) {
        AgentTool tool = new AgentTool();
        tool.setId(id);
        tool.setToolCode(code);
        tool.setToolName(name);
        tool.setCategoryId(categoryId);
        tool.setEnabled(1);
        tool.setSort(1);
        return tool;
    }

    private ToolCategorySaveRequest categoryRequest(String code) {
        ToolCategorySaveRequest req = new ToolCategorySaveRequest();
        req.setCode(code);
        req.setName("测试分类");
        req.setSort(1);
        return req;
    }
}
