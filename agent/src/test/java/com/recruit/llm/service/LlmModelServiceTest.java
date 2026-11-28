package com.recruit.llm.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.category.mapper.SysCategoryMapper;
import com.recruit.common.BusinessException;
import com.recruit.llm.dto.LlmChatRequest;
import com.recruit.llm.dto.LlmModelSaveRequest;
import com.recruit.llm.dto.LlmModelTestRequest;
import com.recruit.llm.entity.LlmModelConfig;
import com.recruit.llm.entity.UserActiveModel;
import com.recruit.llm.enums.ModelScope;
import com.recruit.llm.mapper.LlmModelConfigMapper;
import com.recruit.llm.mapper.UserActiveModelMapper;
import dev.langchain4j.model.chat.ChatModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

/**
 * LlmModelServiceImpl 单元测试（全部 Mockito mock，不依赖 Spring 上下文与数据库）。
 * <p>
 * 覆盖新模型体系：
 * - 系统共享模型（PLATFORM）：仅 ROOT 可录入/编辑/删除，所有用户可见可用；
 * - 用户私有模型（PRIVATE）：仅创建者本人可见、可编辑、可删除、可激活，其他用户（含 ROOT）403；
 * - 激活按用户独立记录（user_active_model），调用/查询均先做可见性校验；
 * - apiKey 脱敏与"**** 占位符不覆盖真实密钥"。
 */
@ExtendWith(MockitoExtension.class)
class LlmModelServiceTest {

    @Mock
    private LlmModelConfigMapper mapper;
    @Mock
    private UserActiveModelMapper userActiveMapper;
    @Mock
    private AesEncryptor encryptor;
    @Mock
    private LlmClient client;
    @Mock
    private ChatModelFactory modelFactory;
    @Mock
    private SysCategoryMapper categoryMapper;
    @Mock
    private com.recruit.agent.service.AgentChatService agentChatService;

    @InjectMocks
    private LlmModelServiceImpl service;

    /** CurrentUserHolder.getUserId/getRole 是静态方法，用 MockedStatic 包装 */
    private MockedStatic<CurrentUserHolder> currentUserHolderMock;

    private static final Long USER_ME = 100L;
    private static final Long OTHER_USER = 999L;
    private static final Long ROOT_ID = 1L;
    private static final String ROLE_USER = "USER";
    private static final String ROLE_ROOT = "ROOT";

    @BeforeEach
    void setUp() {
        currentUserHolderMock = mockStatic(CurrentUserHolder.class);
        currentUserHolderMock.when(CurrentUserHolder::getUserId).thenReturn(USER_ME);
        currentUserHolderMock.when(CurrentUserHolder::getRole).thenReturn(ROLE_USER);
    }

    @AfterEach
    void tearDown() {
        if (currentUserHolderMock != null) {
            currentUserHolderMock.close();
        }
    }

    /** 切换为 ROOT 身份（root 用户 id 固定用 ROOT_ID） */
    private void asRoot() {
        currentUserHolderMock.when(CurrentUserHolder::getRole).thenReturn(ROLE_ROOT);
        currentUserHolderMock.when(CurrentUserHolder::getUserId).thenReturn(ROOT_ID);
    }

    /** 构造一个模型实体 */
    private LlmModelConfig model(Long id, String scope, Long createdBy) {
        LlmModelConfig m = new LlmModelConfig();
        m.setId(id);
        m.setModelId("mid-" + id);
        m.setModelName("name-" + id);
        m.setModelScope(scope);
        m.setCreatedBy(createdBy);
        m.setApiKey("cipher-" + id);
        m.setStatus("ENABLED");
        m.setIsActive(0);
        return m;
    }

    /** 构造保存请求 */
    private LlmModelSaveRequest req(String modelId, String scope) {
        LlmModelSaveRequest r = new LlmModelSaveRequest();
        r.setModelName("n-" + modelId);
        r.setModelId(modelId);
        r.setApiBase("https://x");
        r.setApiKey("sk-new");
        r.setModelScope(scope);
        return r;
    }

    // ==================== 查询 / 可见性 ====================

    @Test
    @DisplayName("list：普通用户只能看到共享模型 + 本人私有模型")
    void list_filtersToSharedAndOwnPrivate() {
        when(mapper.selectList(any())).thenReturn(List.of(
                model(1L, ModelScope.PLATFORM, ROOT_ID),
                model(2L, ModelScope.PRIVATE, USER_ME)));

        var list = service.list(null);

        assertThat(list).hasSize(2);
        // 可见性条件：model_scope = PLATFORM 或 created_by = 当前用户。
        // 注意 mapper 是 mock，不会真正执行 SQL，嵌套条件里的参数不会回填到
        // paramNameValuePairs，因此这里断言 where 片段里的列名，而不是参数值。
        ArgumentCaptor<QueryWrapper> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(mapper).selectList(captor.capture());
        String where = captor.getValue().getSqlSegment();
        assertThat(where).contains("model_scope").contains("created_by");
    }

    @Test
    @DisplayName("list：ROOT 也只能看到共享模型 + 自己的私有模型（严格隔离）")
    void list_rootAlsoOnlySeesSharedAndOwnPrivate() {
        asRoot();
        when(mapper.selectList(any())).thenReturn(List.of(model(1L, ModelScope.PLATFORM, ROOT_ID)));

        var list = service.list(null);

        assertThat(list).hasSize(1);
        ArgumentCaptor<QueryWrapper> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(mapper).selectList(captor.capture());
        // ROOT 与其他用户走同一套可见性条件，不做特殊放行
        String where = captor.getValue().getSqlSegment();
        assertThat(where).contains("model_scope").contains("created_by");
    }

    @Test
    @DisplayName("list：用当前用户激活记录覆盖 is_active 展示，且 apiKey 脱敏")
    void list_marksCurrentUserActiveModel() {
        LlmModelConfig m1 = model(1L, ModelScope.PLATFORM, ROOT_ID);
        LlmModelConfig m2 = model(2L, ModelScope.PRIVATE, USER_ME);
        when(mapper.selectList(any())).thenReturn(List.of(m1, m2));
        UserActiveModel active = new UserActiveModel();
        active.setUserId(USER_ME);
        active.setModelConfigId(2L);
        when(userActiveMapper.selectOne(any())).thenReturn(active);

        List<LlmModelConfig> list = service.list(null);

        assertThat(list.get(0).getIsActive()).isZero();
        assertThat(list.get(1).getIsActive()).isEqualTo(1);
        assertThat(list.get(0).getApiKey()).isEqualTo("****");
    }

    @Test
    @DisplayName("getById：ROOT 访问他人私有模型 → 403（严格隔离）")
    void getById_rootCannotSeeOthersPrivate() {
        asRoot();
        when(mapper.selectById(9L)).thenReturn(model(9L, ModelScope.PRIVATE, OTHER_USER));

        assertThatThrownBy(() -> service.getById(9L))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
    }

    @Test
    @DisplayName("getById：共享模型所有用户可见，返回脱敏")
    void getById_sharedVisibleToAll() {
        when(mapper.selectById(3L)).thenReturn(model(3L, ModelScope.PLATFORM, ROOT_ID));

        LlmModelConfig result = service.getById(3L);

        assertThat(result.getApiKey()).isEqualTo("****");
    }

    @Test
    @DisplayName("未登录调用 → 401")
    void unauthenticated_throws401() {
        currentUserHolderMock.when(CurrentUserHolder::getUserId).thenReturn(null);

        assertThatThrownBy(() -> service.list(null))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(401));
    }

    // ==================== 新增 ====================

    @Test
    @DisplayName("普通用户新增模型 → 强制 PRIVATE（传 PLATFORM 也覆盖）")
    void create_userForcedPrivate() {
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        when(encryptor.encrypt("sk-new")).thenReturn("cipher");

        service.create(req("mid", ModelScope.PLATFORM));

        verify(mapper).insert(argThat((LlmModelConfig e) ->
                ModelScope.PRIVATE.equals(e.getModelScope()) && USER_ME.equals(e.getCreatedBy())));
    }

    @Test
    @DisplayName("ROOT 新增模型不传 scope → 默认为系统共享 PLATFORM")
    void create_rootDefaultsToShared() {
        asRoot();
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        when(encryptor.encrypt("sk-new")).thenReturn("cipher");

        service.create(req("mid", null));

        verify(mapper).insert(argThat((LlmModelConfig e) ->
                ModelScope.PLATFORM.equals(e.getModelScope()) && ROOT_ID.equals(e.getCreatedBy())));
    }

    @Test
    @DisplayName("ROOT 新增模型显式传 PRIVATE → 保存为私有")
    void create_rootCanChoosePrivate() {
        asRoot();
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        when(encryptor.encrypt("sk-new")).thenReturn("cipher");

        service.create(req("mid", ModelScope.PRIVATE));

        verify(mapper).insert(argThat((LlmModelConfig e) ->
                ModelScope.PRIVATE.equals(e.getModelScope())));
    }

    @Test
    @DisplayName("ROOT 新增模型传非法 scope → 400")
    void create_rootInvalidScope_throws400() {
        asRoot();
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);

        assertThatThrownBy(() -> service.create(req("mid", "BUILTIN")))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(400));
        verify(mapper, never()).insert(any(LlmModelConfig.class));
    }

    // ==================== 编辑 ====================

    @Test
    @DisplayName("普通用户编辑共享模型 → 403")
    void update_sharedByUser_throws403() {
        when(mapper.selectById(1L)).thenReturn(model(1L, ModelScope.PLATFORM, ROOT_ID));

        assertThatThrownBy(() -> service.update(1L, req("mid-1", null)))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
    }

    @Test
    @DisplayName("ROOT 编辑他人私有模型 → 403（严格隔离）")
    void update_othersPrivateByRoot_throws403() {
        asRoot();
        when(mapper.selectById(2L)).thenReturn(model(2L, ModelScope.PRIVATE, OTHER_USER));

        assertThatThrownBy(() -> service.update(2L, req("mid-2", null)))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
    }

    @Test
    @DisplayName("创建者编辑自己的私有模型 → 成功，密钥重新加密落库")
    void update_ownPrivate_ok() {
        LlmModelConfig existing = model(2L, ModelScope.PRIVATE, USER_ME);
        when(mapper.selectById(2L)).thenReturn(existing);
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        when(encryptor.encrypt("sk-new")).thenReturn("cipher-new");

        LlmModelConfig result = service.update(2L, req("mid-2", null));

        // 密钥确实重新加密（服务内部对同一个 entity 先加密、返回前再脱敏，所以校验加密调用本身）
        verify(encryptor).encrypt("sk-new");
        // 返回体必须脱敏，不能把密钥密文带回前端
        assertThat(result.getApiKey()).isEqualTo("****");
        verify(mapper).updateById(existing);
    }

    @Test
    @DisplayName("普通用户编辑时传 scope → 被忽略，仍保持私有")
    void update_userScopeIgnored() {
        LlmModelConfig existing = model(2L, ModelScope.PRIVATE, USER_ME);
        when(mapper.selectById(2L)).thenReturn(existing);
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        when(encryptor.encrypt("sk-new")).thenReturn("cipher-new");

        service.update(2L, req("mid-2", ModelScope.PLATFORM));

        assertThat(existing.getModelScope()).isEqualTo(ModelScope.PRIVATE);
    }

    @Test
    @DisplayName("ROOT 把共享模型改为私有 → scope 变更，且取消其系统默认标记")
    void update_rootFlipsSharedToPrivate() {
        asRoot();
        LlmModelConfig existing = model(1L, ModelScope.PLATFORM, ROOT_ID);
        existing.setIsActive(1);
        when(mapper.selectById(1L)).thenReturn(existing);
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        when(encryptor.encrypt("sk-new")).thenReturn("cipher-new");

        service.update(1L, req("mid-1", ModelScope.PRIVATE));

        assertThat(existing.getModelScope()).isEqualTo(ModelScope.PRIVATE);
        assertThat(existing.getIsActive()).isZero();
    }

    @Test
    @DisplayName("edit 提交脱敏占位符 **** → 不覆盖真实密钥")
    void update_maskedPlaceholder_keepsKey() {
        LlmModelConfig existing = model(2L, ModelScope.PRIVATE, USER_ME);
        when(mapper.selectById(2L)).thenReturn(existing);
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        LlmModelSaveRequest request = req("mid-2", null);
        request.setApiKey("****");

        service.update(2L, request);

        verify(encryptor, never()).encrypt(anyString());
        verify(mapper).updateById(existing);
    }

    // ==================== 删除 ====================

    @Test
    @DisplayName("普通用户删除共享模型 → 403")
    void delete_sharedByUser_throws403() {
        when(mapper.selectById(1L)).thenReturn(model(1L, ModelScope.PLATFORM, ROOT_ID));

        assertThatThrownBy(() -> service.delete(1L))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
        verify(mapper, never()).deleteById(any(Long.class));
    }

    @Test
    @DisplayName("创建者删除自己的私有模型 → 成功，并清理用户激活记录")
    void delete_ownPrivate_ok() {
        when(mapper.selectById(2L)).thenReturn(model(2L, ModelScope.PRIVATE, USER_ME));

        service.delete(2L);

        verify(userActiveMapper).delete(any(QueryWrapper.class));
        verify(mapper).deleteById(2L);
    }

    @Test
    @DisplayName("ROOT 删除非默认的共享模型 → 成功")
    void delete_sharedByRoot_ok() {
        asRoot();
        when(mapper.selectById(1L)).thenReturn(model(1L, ModelScope.PLATFORM, ROOT_ID));

        service.delete(1L);

        verify(userActiveMapper).delete(any(QueryWrapper.class));
        verify(mapper).deleteById(1L);
    }

    @Test
    @DisplayName("系统默认共享模型不允许删除")
    void delete_defaultModel_blocked() {
        asRoot();
        LlmModelConfig existing = model(1L, ModelScope.PLATFORM, ROOT_ID);
        existing.setIsActive(1);
        when(mapper.selectById(1L)).thenReturn(existing);

        assertThatThrownBy(() -> service.delete(1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("默认");
        verify(mapper, never()).deleteById(any(Long.class));
    }

    // ==================== 激活 ====================

    @Test
    @DisplayName("首次激活 → 新增用户激活记录")
    void activate_firstTime_insertsUserActive() {
        when(mapper.selectById(2L)).thenReturn(model(2L, ModelScope.PRIVATE, USER_ME));
        when(userActiveMapper.selectOne(any())).thenReturn(null);

        service.activate(2L);

        ArgumentCaptor<UserActiveModel> captor = ArgumentCaptor.forClass(UserActiveModel.class);
        verify(userActiveMapper).insert(captor.capture());
        assertThat(captor.getValue().getUserId()).isEqualTo(USER_ME);
        assertThat(captor.getValue().getModelConfigId()).isEqualTo(2L);
    }

    @Test
    @DisplayName("已有激活记录 → 更新为新的模型（互不影响其他用户）")
    void activate_existingRecord_updates() {
        when(mapper.selectById(3L)).thenReturn(model(3L, ModelScope.PRIVATE, USER_ME));
        UserActiveModel active = new UserActiveModel();
        active.setId(5L);
        active.setUserId(USER_ME);
        active.setModelConfigId(2L);
        when(userActiveMapper.selectOne(any())).thenReturn(active);

        service.activate(3L);

        assertThat(active.getModelConfigId()).isEqualTo(3L);
        verify(userActiveMapper).updateById(active);
        verify(userActiveMapper, never()).insert(any(UserActiveModel.class));
    }

    @Test
    @DisplayName("ROOT 激活共享模型 → 同步系统默认（写回 is_active）")
    void activate_rootShared_setsSystemDefault() {
        asRoot();
        LlmModelConfig shared = model(1L, ModelScope.PLATFORM, ROOT_ID);
        when(mapper.selectById(1L)).thenReturn(shared);
        when(userActiveMapper.selectOne(any())).thenReturn(null);

        service.activate(1L);

        assertThat(shared.getIsActive()).isEqualTo(1);
        verify(mapper).update(isNull(), any(UpdateWrapper.class));
        verify(mapper).updateById(shared);
    }

    @Test
    @DisplayName("普通用户激活共享模型 → 只写个人激活记录，不改系统默认")
    void activate_sharedByUser_onlyPersonal() {
        LlmModelConfig shared = model(1L, ModelScope.PLATFORM, ROOT_ID);
        when(mapper.selectById(1L)).thenReturn(shared);
        when(userActiveMapper.selectOne(any())).thenReturn(null);

        service.activate(1L);

        verify(userActiveMapper).insert(any(UserActiveModel.class));
        verify(mapper, never()).updateById(any(LlmModelConfig.class));
    }

    @Test
    @DisplayName("普通用户激活他人私有模型 → 403")
    void activate_othersPrivate_throws403() {
        when(mapper.selectById(2L)).thenReturn(model(2L, ModelScope.PRIVATE, OTHER_USER));

        assertThatThrownBy(() -> service.activate(2L))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
    }

    @Test
    @DisplayName("已停用的模型不能被激活")
    void activate_disabled_throws() {
        LlmModelConfig disabled = model(2L, ModelScope.PRIVATE, USER_ME);
        disabled.setStatus("DISABLED");
        when(mapper.selectById(2L)).thenReturn(disabled);

        assertThatThrownBy(() -> service.activate(2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("停用");
    }

    // ==================== 调用 ====================

    @Test
    @DisplayName("chat：使用当前用户激活的私有模型调用")
    void chat_usesUserActivatedModel() {
        LlmModelConfig mine = model(7L, ModelScope.PRIVATE, USER_ME);
        UserActiveModel active = new UserActiveModel();
        active.setUserId(USER_ME);
        active.setModelConfigId(7L);
        when(userActiveMapper.selectOne(any())).thenReturn(active);
        when(mapper.selectById(7L)).thenReturn(mine);
        when(encryptor.decrypt("cipher-7")).thenReturn("sk-7");
        ChatModel chatModel = mock(ChatModel.class);
        when(modelFactory.build(mine)).thenReturn(chatModel);
        when(agentChatService.chat(chatModel, "hi", null))
                .thenReturn(new com.recruit.agent.dto.ChatResult(11L, "reply"));

        LlmChatRequest request = new LlmChatRequest();
        request.setPrompt("hi");

        var response = service.chat(request);
        assertThat(response.getReply()).isEqualTo("reply");
        assertThat(response.getSessionId()).isEqualTo(11L);
    }

    @Test
    @DisplayName("chat：未个人激活时回退系统默认共享模型")
    void chat_fallsBackToSystemDefault() {
        when(userActiveMapper.selectOne(any())).thenReturn(null);
        LlmModelConfig def = model(1L, ModelScope.PLATFORM, ROOT_ID);
        when(mapper.selectOne(any())).thenReturn(def);
        when(encryptor.decrypt("cipher-1")).thenReturn("sk-1");
        ChatModel chatModel = mock(ChatModel.class);
        when(modelFactory.build(def)).thenReturn(chatModel);
        when(agentChatService.chat(chatModel, "hi", null))
                .thenReturn(new com.recruit.agent.dto.ChatResult(12L, "default-reply"));

        LlmChatRequest request = new LlmChatRequest();
        request.setPrompt("hi");

        assertThat(service.chat(request).getReply()).isEqualTo("default-reply");
    }

    @Test
    @DisplayName("chat：当前模型未配置密钥 → 业务异常")
    void chat_missingKey_throws() {
        when(userActiveMapper.selectOne(any())).thenReturn(null);
        when(mapper.selectOne(any())).thenReturn(model(1L, ModelScope.PLATFORM, ROOT_ID));
        when(encryptor.decrypt("cipher-1")).thenReturn("");

        LlmChatRequest request = new LlmChatRequest();
        request.setPrompt("hi");

        assertThatThrownBy(() -> service.chat(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("密钥");
        verify(modelFactory, never()).build(any());
    }

    @Test
    @DisplayName("chat：没有任何可用模型 → 业务异常")
    void chat_noModelAvailable_throws() {
        when(userActiveMapper.selectOne(any())).thenReturn(null);
        when(mapper.selectOne(any())).thenReturn(null);

        LlmChatRequest request = new LlmChatRequest();
        request.setPrompt("hi");

        assertThatThrownBy(() -> service.chat(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("暂无可用模型");
    }

    @Test
    @DisplayName("getCurrent：返回当前用户激活的模型")
    void getCurrent_returnsUserActivatedModel() {
        LlmModelConfig mine = model(7L, ModelScope.PRIVATE, USER_ME);
        UserActiveModel active = new UserActiveModel();
        active.setUserId(USER_ME);
        active.setModelConfigId(7L);
        when(userActiveMapper.selectOne(any())).thenReturn(active);
        when(mapper.selectById(7L)).thenReturn(mine);

        assertThat(service.getCurrent().getId()).isEqualTo(7L);
    }

    @Test
    @DisplayName("test 连接测试接口本身不做可见性限制（不依赖 DB 记录）")
    void test_noVisibilityCheck() {
        LlmClient.TestResult result = new LlmClient.TestResult(true, "连接成功", null);
        when(client.testConnection("https://x", "k", "m")).thenReturn(result);

        var res = service.test(new LlmModelTestRequest() {{
            setApiBase("https://x");
            setApiKey("k");
            setModelId("m");
        }});

        assertThat(res.success()).isTrue();
        verify(userActiveMapper, never()).selectOne(any());
    }
}
