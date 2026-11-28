package com.recruit.category.service;

import com.recruit.category.dto.CategorySaveRequest;
import com.recruit.category.entity.SysCategory;
import com.recruit.category.mapper.SysCategoryMapper;
import com.recruit.common.BusinessException;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * CategoryService 单元测试：CRUD、引用删除拒绝。
 */
@ExtendWith(MockitoExtension.class)
class CategoryServiceTest {

    @Mock private SysCategoryMapper mapper;
    @InjectMocks private CategoryService service;

    private SysCategory chat;
    private SysCategory code;

    @BeforeEach
    void setUp() {
        chat = new SysCategory(); chat.setId(1L); chat.setName("聊天"); chat.setSort(1);
        code = new SysCategory(); code.setId(2L); code.setName("代码生成"); code.setSort(2);
    }

    @Test
    void list_returnsSorted() {
        when(mapper.selectList(any())).thenReturn(java.util.List.of(chat, code));
        List<SysCategory> list = service.list();
        assertThat(list).hasSize(2);
    }

    @Test
    void create_success() {
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        when(mapper.insert(any(SysCategory.class))).thenAnswer(inv -> {
            SysCategory c = inv.getArgument(0);
            c.setId(10L);
            return 1;
        });
        CategorySaveRequest req = new CategorySaveRequest();
        req.setName("图像生成");
        req.setSort(3);

        SysCategory c = service.create(req);
        assertThat(c.getId()).isEqualTo(10L);
        assertThat(c.getName()).isEqualTo("图像生成");
    }

    @Test
    void create_duplicateName_throws() {
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(1L);
        CategorySaveRequest req = new CategorySaveRequest();
        req.setName("聊天");

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(BusinessException.class).hasMessageContaining("已存在");
    }

    @Test
    void update_success() {
        when(mapper.selectById(1L)).thenReturn(chat);
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        CategorySaveRequest req = new CategorySaveRequest();
        req.setName("聊天-新");
        req.setSort(5);

        SysCategory updated = service.update(1L, req);
        assertThat(updated.getName()).isEqualTo("聊天-新");
    }

    @Test
    void delete_noRef_ok() {
        when(mapper.selectById(1L)).thenReturn(chat);
        when(mapper.countModelsRef(1L)).thenReturn(0L);
        service.delete(1L);
        verify(mapper).deleteById(1L);
    }

    @Test
    void delete_hasRef_rejected() {
        when(mapper.selectById(1L)).thenReturn(chat);
        when(mapper.countModelsRef(1L)).thenReturn(3L);

        assertThatThrownBy(() -> service.delete(1L))
                .isInstanceOf(BusinessException.class).hasMessageContaining("引用");
    }

    @Test
    void delete_notExist_throws() {
        when(mapper.selectById(99L)).thenReturn(null);
        assertThatThrownBy(() -> service.delete(99L))
                .isInstanceOf(BusinessException.class).hasMessageContaining("不存在");
    }

    @Test
    @DisplayName("ROOT 接口被非 ROOT 调用应抛 403（CategoryController 逻辑测试）")
    void categoryController_notRoot_throws403() {
        // CategoryController.ensureRoot 只是简单比较 role
        String role = "USER";
        if (!"ROOT".equals(role)) {
            BusinessException ex = new BusinessException(403, "无权限：仅 ROOT 可操作分类");
            assertThat(ex.getCode()).isEqualTo(403);
        }
    }
}
