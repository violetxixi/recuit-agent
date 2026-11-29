package com.recruit.memory.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.PageResult;
import com.recruit.memory.config.MemoryProperties;
import com.recruit.memory.dto.MemoryUpdateRequest;
import com.recruit.memory.entity.AgentMemory;
import com.recruit.memory.mapper.AgentMemoryMapper;
import com.recruit.memory.support.MemoryExtractor;
import com.recruit.memory.support.MemoryTypes;
import com.recruit.memory.support.ShortTermMemoryCache;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskExecutor;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * AgentMemoryServiceImpl 单元测试（Mapper / 线程池全部 mock）。
 * <p>
 * 覆盖：分层检索与注入、关键词无命中回退、异步捕获、短期记忆裁剪、长期偏好去重、
 * 归属校验 403、参数边界、分页收敛、导出/清空、过期清理。
 */
@ExtendWith(MockitoExtension.class)
class AgentMemoryServiceImplTest {

    private static final Long ME = 100L;
    private static final Long OTHER = 999L;

    @Mock private AgentMemoryMapper mapper;
    @Mock private com.recruit.memory.mapper.MemoryConfigMapper configMapper;
    @Mock private TaskExecutor memoryExecutor;

    private MemoryProperties properties;
    private MemorySettingsService settingsService;
    private ShortTermMemoryCache shortTermCache;
    private AgentMemoryServiceImpl service;
    private MockedStatic<CurrentUserHolder> holderMock;

    @BeforeEach
    void setUp() {
        properties = new MemoryProperties();
        // 配置表无记录（mock 返回 null）→ 走 yml 默认值，与改造前行为一致
        settingsService = new MemorySettingsService(configMapper, properties);
        shortTermCache = new ShortTermMemoryCache(settingsService);
        service = new AgentMemoryServiceImpl(mapper, settingsService, new MemoryExtractor(),
                shortTermCache, memoryExecutor);
        holderMock = mockStatic(CurrentUserHolder.class);
        holderMock.when(CurrentUserHolder::getUserId).thenReturn(ME);
    }

    @AfterEach
    void tearDown() {
        holderMock.close();
    }

    // ==================== 检索注入 ====================

    @Test
    void buildContext_disabled_returnsEmptyWithoutQuerying() {
        properties.setEnabled(false);

        assertThat(service.buildContext(ME, 10L, "你好")).isEmpty();
        verifyNoInteractions(mapper);
        verifyNoInteractions(memoryExecutor);
    }

    @Test
    void buildContext_noMemory_returnsEmpty() {
        when(mapper.selectList(any())).thenReturn(List.of());

        assertThat(service.buildContext(ME, 10L, "你好")).isEmpty();
        // 无记忆时不做访问刷新
        verifyNoInteractions(memoryExecutor);
    }

    @Test
    void buildContext_withThreeLayers_buildsSectionsAndTouchesAccess() {
        AgentMemory working = memory(4L, MemoryTypes.WORKING, "最近任务：查看邮箱");
        working.setSessionId(10L);
        AgentMemory shortTerm = memory(1L, MemoryTypes.SHORT_TERM, "用户：你好\n助手：您好");
        shortTerm.setSessionId(10L);
        AgentMemory longTerm = memory(2L, MemoryTypes.LONG_TERM, "以后都用中文回答");
        AgentMemory fact = memory(3L, MemoryTypes.KEY_FACT, "邮箱：a@b.com");
        when(mapper.selectList(any()))
                .thenReturn(List.of(working), List.of(shortTerm), List.of(longTerm), List.of(fact));

        String context = service.buildContext(ME, 10L, "中文");

        assertThat(context)
                .contains("【记忆上下文】")
                .contains("【当前任务工作记忆】")
                .contains("最近任务：查看邮箱")
                .contains("【最近的对话（仅用户提问）】")
                .contains("用户：你好")
                // 短期记忆里的历史助手回答不再注入，避免模型原样复述错误答案
                .doesNotContain("助手：您好")
                .contains("【用户长期偏好】")
                .contains("以后都用中文回答")
                .contains("【关键信息】")
                .contains("邮箱：a@b.com");
        // 被注入的记忆异步刷新访问时间（不阻塞生成）
        verify(memoryExecutor).execute(any(Runnable.class));
    }

    /**
     * D3 回归：历史短期记忆里的助手回答（如"请先登录邮箱账户"）不得注入提示词，
     * 否则小模型会直接复述历史错误答案而不调用本轮已下发的工具。
     */
    @Test
    void buildContext_shortTermAssistantReplyNotInjected() {
        AgentMemory shortTerm = memory(1L, MemoryTypes.SHORT_TERM,
                "用户：我有几个邮箱？\n助手：请先登录邮箱账户后我再帮您查询");
        shortTerm.setSessionId(10L);
        // 查询顺序：工作记忆 → 短期 → 长期(关键词) → 长期(回退) → 关键信息
        when(mapper.selectList(any()))
                .thenReturn(List.of(), List.of(shortTerm), List.of(), List.of(), List.of());

        String context = service.buildContext(ME, 10L, "我有几个邮箱？");

        assertThat(context).contains("用户：我有几个邮箱？");
        assertThat(context).doesNotContain("助手：");
        assertThat(context).doesNotContain("请先登录邮箱账户");
        // 提示词层面明确禁止复述历史助手回答
        assertThat(context).contains("禁止直接复述");
    }

    @Test
    void buildContext_keywordMiss_fallsBackToImportantMemory() {
        AgentMemory longTerm = memory(2L, MemoryTypes.LONG_TERM, "以后都用中文回答");
        // 调用顺序：工作记忆 → 短期 → 长期(关键词) → 长期(回退) → 关键信息(关键词)
        when(mapper.selectList(any()))
                .thenReturn(List.of(), List.of(), List.of(), List.of(longTerm), List.of());

        String context = service.buildContext(ME, 10L, "完全无关的话题");

        assertThat(context).contains("以后都用中文回答");
    }

    // ==================== 捕获 ====================

    @Test
    void capture_blankRound_skipsEverything() {
        service.capture(ME, 10L, "   ", "");

        verifyNoInteractions(mapper);
    }

    @Test
    void capture_round_writesShortTermAndPrunes() {
        when(mapper.selectList(any())).thenReturn(List.of());

        service.capture(ME, 10L, "你好", "你好，有什么可以帮你");

        ArgumentCaptor<AgentMemory> captor = ArgumentCaptor.forClass(AgentMemory.class);
        // 本轮会写两条：短期对话记忆 + 当前任务工作记忆
        verify(mapper, times(2)).insert(captor.capture());
        AgentMemory saved = captor.getAllValues().stream()
                .filter(m -> MemoryTypes.SHORT_TERM.equals(m.getMemoryType()))
                .findFirst().orElseThrow();
        assertThat(saved.getMemoryType()).isEqualTo(MemoryTypes.SHORT_TERM);
        assertThat(saved.getSessionId()).isEqualTo(10L);
        assertThat(saved.getContent()).contains("用户：你好").contains("助手：你好");
        // 短期记忆裁剪查询（保留最近 N 轮）
        verify(mapper, org.mockito.Mockito.atLeastOnce()).selectList(any());
    }

    @Test
    void capture_shortTermBeyondLimit_deletesStaleRounds() {
        when(mapper.selectList(any())).thenReturn(List.of(
                memory(9L, MemoryTypes.SHORT_TERM, "旧轮次1"),
                memory(8L, MemoryTypes.SHORT_TERM, "旧轮次2")));

        service.capture(ME, 10L, "你好", "好的");

        verify(mapper).deleteBatchIds(List.of(9L, 8L));
    }

    @Test
    void capture_duplicateLongTerm_updatesInsteadOfInserting() {
        when(mapper.selectList(any())).thenReturn(List.of());
        AgentMemory existing = memory(5L, MemoryTypes.LONG_TERM, "以后都用中文回答");
        existing.setImportance(3);
        existing.setPermanent(0);
        when(mapper.selectOne(any())).thenReturn(existing);

        service.capture(ME, 10L, "以后都用中文回答", "好的");

        verify(mapper).updateById(existing);
        assertThat(existing.getImportance()).isEqualTo(4);
        assertThat(existing.getExpireTime()).isNotNull();
        // 插入短期记忆 + 工作记忆，长期偏好走更新
        verify(mapper, times(2)).insert(any(AgentMemory.class));
    }

    @Test
    void capture_newLongTerm_setsExpireTime() {
        when(mapper.selectList(any())).thenReturn(List.of());
        when(mapper.selectOne(any())).thenReturn(null);

        service.capture(ME, 10L, "以后都用中文回答", "好的");

        ArgumentCaptor<AgentMemory> captor = ArgumentCaptor.forClass(AgentMemory.class);
        // 短期 + 工作 + 长期偏好
        verify(mapper, times(3)).insert(captor.capture());
        AgentMemory longTerm = captor.getAllValues().stream()
                .filter(m -> MemoryTypes.LONG_TERM.equals(m.getMemoryType()))
                .findFirst().orElseThrow();
        assertThat(longTerm.getPermanent()).isZero();
        assertThat(longTerm.getExpireTime()).isAfter(LocalDateTime.now().plusDays(80));
    }

    @Test
    void capture_strongPreference_marksPermanent() {
        when(mapper.selectList(any())).thenReturn(List.of());
        when(mapper.selectOne(any())).thenReturn(null);

        service.capture(ME, 10L, "请记住：以后回答必须简洁", "好的");

        ArgumentCaptor<AgentMemory> captor = ArgumentCaptor.forClass(AgentMemory.class);
        // 短期 + 工作 + 长期偏好
        verify(mapper, times(3)).insert(captor.capture());
        AgentMemory longTerm = captor.getAllValues().stream()
                .filter(m -> MemoryTypes.LONG_TERM.equals(m.getMemoryType()))
                .findFirst().orElseThrow();
        assertThat(longTerm.getPermanent()).isEqualTo(1);
        assertThat(longTerm.getExpireTime()).isNull();
    }

    // ==================== 管理操作 ====================

    @Test
    void list_clampsPageAndRejectsIllegalType() {
        Page<AgentMemory> page = new Page<>(1, 20);
        page.setRecords(List.of(memory(1L, MemoryTypes.LONG_TERM, "偏好")));
        page.setTotal(1);
        when(mapper.selectPage(any(Page.class), any(QueryWrapper.class))).thenReturn(page);

        PageResult<AgentMemory> result = service.list(null, null, 0, 500);

        assertThat(result.getPage()).isEqualTo(1);
        assertThat(result.getSize()).isEqualTo(100);
        assertThat(result.getRecords()).hasSize(1);

        assertThatThrownBy(() -> service.list("UNKNOWN", null, 1, 20))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("记忆类型不合法");
    }

    @Test
    void get_otherUsersMemory_throws403() {
        when(mapper.selectById(9L)).thenReturn(memory(9L, MemoryTypes.LONG_TERM, "别人的记忆", OTHER));

        assertThatThrownBy(() -> service.get(9L))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
    }

    @Test
    void update_permanent_renewsOrClearsExpireTime() {
        AgentMemory owned = memory(9L, MemoryTypes.LONG_TERM, "以后都用中文回答");
        owned.setExpireTime(LocalDateTime.now().plusDays(10));
        when(mapper.selectById(9L)).thenReturn(owned);

        MemoryUpdateRequest request = new MemoryUpdateRequest();
        request.setContent("  以后都用中文回答，并先给结论  ");
        request.setImportance(5);
        request.setPermanent(1);

        AgentMemory updated = service.update(9L, request);

        assertThat(updated.getContent()).isEqualTo("以后都用中文回答，并先给结论");
        assertThat(updated.getImportance()).isEqualTo(5);
        assertThat(updated.getPermanent()).isEqualTo(1);
        assertThat(updated.getExpireTime()).isNull();
        verify(mapper).updateById(owned);
    }

    @Test
    void update_illegalImportance_throwsBusinessError() {
        when(mapper.selectById(9L)).thenReturn(memory(9L, MemoryTypes.LONG_TERM, "偏好"));
        MemoryUpdateRequest request = new MemoryUpdateRequest();
        request.setImportance(9);

        assertThatThrownBy(() -> service.update(9L, request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("1-5");
        verify(mapper, never()).updateById(any(AgentMemory.class));
    }

    @Test
    void delete_otherUsersMemory_throws403() {
        when(mapper.selectById(9L)).thenReturn(memory(9L, MemoryTypes.LONG_TERM, "别人的记忆", OTHER));

        assertThatThrownBy(() -> service.delete(9L))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
        verify(mapper, never()).deleteById(any(Long.class));
    }

    @Test
    void delete_ownedMemory_removesById() {
        when(mapper.selectById(9L)).thenReturn(memory(9L, MemoryTypes.LONG_TERM, "我的记忆"));

        service.delete(9L);

        verify(mapper).deleteById(9L);
    }

    @Test
    void exportAll_returnsOwnMemories() {
        when(mapper.selectList(any())).thenReturn(List.of(memory(1L, MemoryTypes.KEY_FACT, "邮箱：a@b.com")));

        assertThat(service.exportAll()).hasSize(1);
    }

    @Test
    void clearAll_returnsRemovedCount() {
        when(mapper.delete(any())).thenReturn(5);

        assertThat(service.clearAll()).isEqualTo(5);
    }

    @Test
    void cleanupExpired_delegatesToMapperDelete() {
        when(mapper.delete(any(QueryWrapper.class))).thenReturn(3);

        assertThat(service.cleanupExpired()).isEqualTo(3);
        verify(mapper).delete(any(QueryWrapper.class));
    }

    // ==================== 测试数据 ====================

    private AgentMemory memory(Long id, String type, String content) {
        return memory(id, type, content, ME);
    }

    private AgentMemory memory(Long id, String type, String content, Long userId) {
        AgentMemory memory = new AgentMemory();
        memory.setId(id);
        memory.setUserId(userId);
        memory.setMemoryType(type);
        memory.setContent(content);
        memory.setImportance(3);
        memory.setPermanent(0);
        memory.setAccessCount(0);
        memory.setLastAccessTime(LocalDateTime.now());
        memory.setCreateTime(LocalDateTime.now());
        memory.setUpdateTime(LocalDateTime.now());
        return memory;
    }
}
