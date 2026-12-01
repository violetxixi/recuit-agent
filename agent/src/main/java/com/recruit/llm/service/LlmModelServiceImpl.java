package com.recruit.llm.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.recruit.agent.dto.ChatResult;
import com.recruit.agent.service.AgentChatService;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.category.entity.SysCategory;
import com.recruit.category.mapper.SysCategoryMapper;
import com.recruit.common.BusinessException;
import com.recruit.llm.dto.LlmChatRequest;
import com.recruit.llm.dto.LlmChatResponse;
import com.recruit.llm.dto.LlmModelSaveRequest;
import com.recruit.llm.dto.LlmModelTestRequest;
import com.recruit.llm.entity.LlmModelConfig;
import com.recruit.llm.entity.UserActiveModel;
import com.recruit.llm.enums.ModelScope;
import com.recruit.llm.mapper.LlmModelConfigMapper;
import com.recruit.llm.mapper.UserActiveModelMapper;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * LLM 模型管理服务实现。
 * <p>
 * 模型体系（系统不再内置任何预设模型）：
 * <ul>
 *   <li>系统共享模型 PLATFORM：仅 ROOT 可录入/编辑/删除，所有登录用户可见且可直接调用；</li>
 *   <li>用户私有模型 PRIVATE：仅创建者本人可见、可编辑、可使用，其他用户（含 ROOT）一律 403。</li>
 * </ul>
 * 其余关键点：
 * <ol>
 *   <li>apiKey 落库前 AES 加密，列表/详情返回前脱敏为 ****；前端原样回传 **** 视为不修改密钥。</li>
 *   <li>激活模型按用户独立记录在 user_active_model，互不影响；用户未激活时回退系统默认共享模型。</li>
 *   <li>model_id 全局唯一，新增/更新时校验。</li>
 * </ol>
 */
@Service
public class LlmModelServiceImpl implements LlmModelService {

    private static final Logger log = LoggerFactory.getLogger(LlmModelServiceImpl.class);
    private static final String STATUS_ENABLED = "ENABLED";
    private static final String ROLE_ROOT = "ROOT";
    /** 返回前端时的 API 密钥脱敏占位符；前端原样回传时表示不修改密钥 */
    private static final String MASKED_API_KEY = "****";

    private final LlmModelConfigMapper mapper;
    private final UserActiveModelMapper userActiveMapper;
    private final AesEncryptor encryptor;
    private final LlmClient client;
    private final ChatModelFactory modelFactory;
    private final SysCategoryMapper categoryMapper;
    /**
     * Agent 对话编排：把 @Tool 工具接入模型调用（工具调用循环）。
     * <p>
     * 这里必须 {@code @Lazy}：MailClassifyService / ResumeService 依赖 LlmModelService，
     * 而 AgentChatService 又持有它们的工具 Bean，直接注入会形成
     * LlmModelServiceImpl → AgentChatService → 工具 → Service → LlmModelService 的构造器循环依赖
     * （Spring Boot 3 默认禁止循环引用）。延迟到首次对话时再解析，启动即不再成环。
     */
    private final AgentChatService agentChatService;
    /** 聊天附件：抽取文本并注入模型上下文 */
    private final ChatAttachmentService chatAttachmentService;

    public LlmModelServiceImpl(LlmModelConfigMapper mapper, UserActiveModelMapper userActiveMapper,
                               AesEncryptor encryptor, LlmClient client,
                               ChatModelFactory modelFactory, SysCategoryMapper categoryMapper,
                               @Lazy AgentChatService agentChatService,
                               ChatAttachmentService chatAttachmentService) {
        this.mapper = mapper;
        this.userActiveMapper = userActiveMapper;
        this.encryptor = encryptor;
        this.client = client;
        this.modelFactory = modelFactory;
        this.categoryMapper = categoryMapper;
        this.agentChatService = agentChatService;
        this.chatAttachmentService = chatAttachmentService;
    }

    // ==================== 查询类（全部做可见性过滤/校验） ====================

    @Override
    public List<LlmModelConfig> list(Long categoryId) {
        Long me = currentUserId();
        // 可见性：系统共享 + 本人私有（ROOT 同样看不到别人的私有模型）
        QueryWrapper<LlmModelConfig> wrapper = new QueryWrapper<>();
        wrapper.and(w1 -> w1.eq("model_scope", ModelScope.PLATFORM).or().eq("created_by", me));
        if (categoryId != null) {
            wrapper.eq("category_id", categoryId);
        }
        wrapper.orderByDesc("is_active").orderByAsc("id");
        List<LlmModelConfig> list = mapper.selectList(wrapper);

        // 用"当前用户实际激活的模型"覆盖 is_active 标记，前端即可正确显示各自激活状态
        Long activeId = resolveActiveId(me);
        for (LlmModelConfig m : list) {
            maskApiKey(m);
            if (activeId != null) {
                m.setIsActive(m.getId() != null && m.getId().equals(activeId) ? 1 : 0);
            }
        }
        fillCategoryName(list);
        return list;
    }

    @Override
    public LlmModelConfig getById(Long id) {
        LlmModelConfig config = requireExists(id);
        checkVisibility(config);
        maskApiKey(config);
        fillCategoryName(config);
        Long activeId = resolveActiveId(currentUserId());
        if (activeId != null) {
            config.setIsActive(config.getId().equals(activeId) ? 1 : 0);
        }
        return config;
    }

    // ==================== 写类（全部做可见性/所有权校验） ====================

    @Override
    public LlmModelConfig create(LlmModelSaveRequest request) {
        Long me = currentUserId();
        ensureModelIdUnique(request.getModelId(), null);

        // 普通用户强制私有；ROOT 默认录入系统共享模型，也可显式指定 PRIVATE（root 自己的私有模型）
        String scope = resolveCreateScope(request.getModelScope());

        LocalDateTime now = LocalDateTime.now();
        LlmModelConfig entity = new LlmModelConfig();
        entity.setModelName(request.getModelName());
        entity.setModelScope(scope);
        entity.setCreatedBy(me);
        entity.setApiBase(request.getApiBase());
        entity.setApiKey(encryptor.encrypt(request.getApiKey()));
        entity.setModelId(request.getModelId());
        entity.setCategoryId(validateCategoryId(request.getCategoryId()));
        entity.setIsActive(0);
        entity.setStatus(request.getStatus() == null || request.getStatus().isBlank()
                ? STATUS_ENABLED : request.getStatus());
        entity.setRemark(request.getRemark());
        entity.setCreateTime(now);
        entity.setUpdateTime(now);
        mapper.insert(entity);
        log.info("新增模型成功 id={}, modelId={}, scope={}, createdBy={}",
                entity.getId(), entity.getModelId(), scope, me);
        maskApiKey(entity);
        return entity;
    }

    @Override
    public LlmModelConfig update(Long id, LlmModelSaveRequest request) {
        LlmModelConfig entity = requireExists(id);
        // 共享模型仅 ROOT 可改；私有模型仅创建者本人可改（ROOT 也不行）
        checkOwnership(entity);

        ensureModelIdUnique(request.getModelId(), id);
        entity.setModelName(request.getModelName());
        entity.setApiBase(request.getApiBase());
        entity.setModelId(request.getModelId());
        entity.setCategoryId(validateCategoryId(request.getCategoryId()));
        // apiKey 为空表示不修改原密钥；"****" 是脱敏占位符，前端原样回传时同样视为不修改
        if (request.getApiKey() != null && !request.getApiKey().isBlank()
                && !MASKED_API_KEY.equals(request.getApiKey())) {
            entity.setApiKey(encryptor.encrypt(request.getApiKey()));
        }
        if (request.getStatus() != null && !request.getStatus().isBlank()) {
            entity.setStatus(request.getStatus());
        }
        entity.setRemark(request.getRemark());
        // scope 仅 ROOT 可调整（共享 <-> 私有）；普通用户传了也忽略
        if (ROLE_ROOT.equals(currentRole()) && request.getModelScope() != null
                && !request.getModelScope().isBlank()) {
            String newScope = validateScope(request.getModelScope());
            // 系统默认共享模型被改为私有时，它不能再充当全员兜底
            if (ModelScope.PRIVATE.equals(newScope) && Integer.valueOf(1).equals(entity.getIsActive())) {
                entity.setIsActive(0);
            }
            entity.setModelScope(newScope);
        }
        entity.setUpdateTime(LocalDateTime.now());
        mapper.updateById(entity);
        log.info("更新模型成功 id={}, modelId={}", id, entity.getModelId());
        maskApiKey(entity);
        return entity;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        LlmModelConfig entity = requireExists(id);
        checkOwnership(entity);
        if (Integer.valueOf(1).equals(entity.getIsActive())) {
            throw new BusinessException("系统默认共享模型不允许删除，请先将其它共享模型设为默认");
        }
        // 清理所有用户对该模型的激活记录，避免残留失效引用
        userActiveMapper.delete(new QueryWrapper<UserActiveModel>().eq("model_config_id", id));
        mapper.deleteById(id);
        log.info("删除模型成功 id={}", id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void activate(Long id) {
        Long me = currentUserId();
        LlmModelConfig target = requireExists(id);
        // 可见即可用：共享模型全员可激活；私有模型仅创建者本人可激活
        checkVisibility(target);
        if (!STATUS_ENABLED.equals(target.getStatus())) {
            throw new BusinessException("已停用的模型不能被激活");
        }

        LocalDateTime now = LocalDateTime.now();
        UserActiveModel active = findUserActive(me);
        if (active == null) {
            UserActiveModel created = new UserActiveModel();
            created.setUserId(me);
            created.setModelConfigId(id);
            created.setUpdateTime(now);
            userActiveMapper.insert(created);
        } else if (!id.equals(active.getModelConfigId())) {
            active.setModelConfigId(id);
            active.setUpdateTime(now);
            userActiveMapper.updateById(active);
        }

        // ROOT 激活共享模型时，同步为系统默认模型（新用户/未激活用户的兜底）
        if (ROLE_ROOT.equals(currentRole()) && ModelScope.PLATFORM.equals(scopeOf(target))) {
            UpdateWrapper<LlmModelConfig> clearWrapper = new UpdateWrapper<>();
            clearWrapper.set("is_active", 0);
            mapper.update(null, clearWrapper);
            target.setIsActive(1);
            target.setUpdateTime(now);
            mapper.updateById(target);
        }
        log.info("切换激活模型成功 userId={}, id={}, modelId={}", me, id, target.getModelId());
    }

    @Override
    public LlmClient.TestResult test(LlmModelTestRequest request) {
        // 连接测试本身是临时调用，不依赖 DB 里的记录，不做可见性限制
        return client.testConnection(request.getApiBase(), request.getApiKey(), request.getModelId());
    }

    @Override
    public LlmChatResponse chat(LlmChatRequest request) {
        Long me = currentUserId();
        // 当前用户激活的模型（含可见性校验），无个人激活时回退系统默认共享模型
        LlmModelConfig current = resolveActiveModel(me);

        String plainKey = encryptor.decrypt(current.getApiKey());
        if (plainKey.isEmpty()) {
            throw new BusinessException("当前激活模型未配置 API 密钥，请先在模型管理中填写");
        }
        ChatModel model = modelFactory.build(current);
        log.info("调用模型对话 userId={}, modelId={}, sessionId={}", me, current.getModelId(), request.getSessionId());
        // 附件：displayPrompt 落库展示文件名，effectivePrompt 注入附件正文只发给模型
        ChatAttachmentService.AttachmentContext attachment = chatAttachmentService.buildContext(request.getAttachmentIds());
        String displayPrompt = request.getPrompt() + attachment.displaySuffix();
        String effectivePrompt = attachment.count() > 0
                ? attachment.effectivePrefix() + request.getPrompt()
                : request.getPrompt();
        // 走 Agent 编排：工具调用 + 对话落库（用户消息 + 助手回复）
        ChatResult result = agentChatService.chat(model, displayPrompt, effectivePrompt, request.getSessionId());
        return new LlmChatResponse(result.getSessionId(), result.getReply());
    }

    @Override
    public void chatStream(LlmChatRequest request, com.recruit.llm.stream.ChatStreamSink sink) {
        Long me = currentUserId();
        LlmModelConfig current = resolveActiveModel(me);
        String plainKey = encryptor.decrypt(current.getApiKey());
        if (plainKey.isEmpty()) {
            throw new BusinessException("当前激活模型未配置 API 密钥，请先在模型管理中填写");
        }
        StreamingChatModel model = modelFactory.buildStreaming(current);
        log.info("流式调用模型 userId={}, modelId={}, sessionId={}", me, current.getModelId(), request.getSessionId());
        // 附件处理与同步链路一致
        ChatAttachmentService.AttachmentContext attachment = chatAttachmentService.buildContext(request.getAttachmentIds());
        String displayPrompt = request.getPrompt() + attachment.displaySuffix();
        String effectivePrompt = attachment.count() > 0
                ? attachment.effectivePrefix() + request.getPrompt()
                : request.getPrompt();
        agentChatService.chatStream(model, displayPrompt, effectivePrompt, request.getSessionId(), sink);
    }

    @Override
    public LlmModelConfig getCurrent() {
        return resolveActiveModel(currentUserId());
    }

    @Override
    public LlmModelConfig resolveActiveModelForUser(Long userId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        // 异步线程没有 SecurityContext，必须显式传入 userId，不能走 CurrentUserHolder
        return resolveActiveModel(userId);
    }

    @Override
    public LlmModelConfig resolveVisibleModelForUser(Long userId, String modelId) {
        if (userId == null || modelId == null || modelId.isBlank()) {
            return null;
        }
        QueryWrapper<LlmModelConfig> wrapper = new QueryWrapper<>();
        wrapper.eq("model_id", modelId.trim())
                .eq("status", STATUS_ENABLED)
                .orderByDesc("is_active")
                .last("limit 1");
        LlmModelConfig model = mapper.selectOne(wrapper);
        // 私有模型仅创建者可见，避免配置了别人的私有模型导致越权使用
        if (model == null || !visibleTo(model, userId)) {
            return null;
        }
        return model;
    }

    // ==================== 私有辅助 ====================

    /** 解析当前用户实际使用的模型：优先个人激活，其次系统默认共享模型；不可见/已停用则回退 */
    private LlmModelConfig resolveActiveModel(Long me) {
        UserActiveModel active = findUserActive(me);
        if (active != null && active.getModelConfigId() != null) {
            LlmModelConfig mine = mapper.selectById(active.getModelConfigId());
            if (mine != null && STATUS_ENABLED.equals(mine.getStatus()) && visibleTo(mine, me)) {
                return mine;
            }
        }
        QueryWrapper<LlmModelConfig> wrapper = new QueryWrapper<>();
        wrapper.eq("is_active", 1).eq("status", STATUS_ENABLED).last("limit 1");
        LlmModelConfig def = mapper.selectOne(wrapper);
        if (def == null || !visibleTo(def, me)) {
            throw new BusinessException("暂无可用模型，请先在模型管理中激活一个模型");
        }
        return def;
    }

    /** 解析用于列表/详情展示的"当前激活模型 id"，不抛异常（没有个人激活时返回系统默认） */
    private Long resolveActiveId(Long me) {
        UserActiveModel active = findUserActive(me);
        if (active != null && active.getModelConfigId() != null) {
            return active.getModelConfigId();
        }
        QueryWrapper<LlmModelConfig> wrapper = new QueryWrapper<>();
        wrapper.eq("is_active", 1).last("limit 1");
        LlmModelConfig def = mapper.selectOne(wrapper);
        return def == null ? null : def.getId();
    }

    private UserActiveModel findUserActive(Long userId) {
        QueryWrapper<UserActiveModel> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId).last("limit 1");
        return userActiveMapper.selectOne(wrapper);
    }

    /** 纯可见性判断：共享模型所有人可见；私有模型仅创建者本人可见 */
    private boolean visibleTo(LlmModelConfig model, Long me) {
        if (model == null) return false;
        String scope = scopeOf(model);
        return ModelScope.PLATFORM.equals(scope) || (me != null && me.equals(model.getCreatedBy()));
    }

    /** 可见性校验：不可见 → 403 */
    private void checkVisibility(LlmModelConfig model) {
        if (model == null) throw new BusinessException("模型不存在");
        Long me = currentUserId();
        if (visibleTo(model, me)) return;
        throw new BusinessException(403,
                "无权访问该模型（仅创建者可见，modelId=" + model.getModelId() + "）");
    }

    /**
     * 所有权校验（update/delete 用）：
     * - 共享模型 PLATFORM：仅 ROOT 可操作；
     * - 私有模型 PRIVATE：仅创建者本人可操作（ROOT 也不行）。
     */
    private void checkOwnership(LlmModelConfig model) {
        if (model == null) throw new BusinessException("模型不存在");
        Long me = currentUserId();
        if (ModelScope.PLATFORM.equals(scopeOf(model))) {
            if (!ROLE_ROOT.equals(currentRole())) {
                throw new BusinessException(403, "系统共享模型仅 ROOT 可操作");
            }
            return;
        }
        if (me.equals(model.getCreatedBy())) return;
        throw new BusinessException(403, "无权操作该模型（仅创建者可操作）");
    }

    /** ROOT 默认录入共享模型；普通用户一律私有 */
    private String resolveCreateScope(String requestScope) {
        if (!ROLE_ROOT.equals(currentRole())) {
            return ModelScope.PRIVATE;
        }
        if (requestScope == null || requestScope.isBlank()) {
            return ModelScope.PLATFORM;
        }
        return validateScope(requestScope);
    }

    /** 校验可见范围取值，只允许 PLATFORM / PRIVATE */
    private String validateScope(String scope) {
        if (ModelScope.PLATFORM.equals(scope) || ModelScope.PRIVATE.equals(scope)) {
            return scope;
        }
        throw new BusinessException(400, "非法的可见范围：仅支持 PLATFORM / PRIVATE");
    }

    private String scopeOf(LlmModelConfig model) {
        return model.getModelScope() == null ? ModelScope.PRIVATE : model.getModelScope();
    }

    private Long currentUserId() {
        Long id = CurrentUserHolder.getUserId();
        if (id == null) throw new BusinessException(401, "未登录");
        return id;
    }

    private String currentRole() {
        String r = CurrentUserHolder.getRole();
        return r == null ? "" : r;
    }

    /** 按 id 查，不存在抛业务异常 */
    private LlmModelConfig requireExists(Long id) {
        LlmModelConfig entity = mapper.selectById(id);
        if (entity == null) {
            throw new BusinessException("模型不存在，id=" + id);
        }
        return entity;
    }

    /** model_id 唯一性校验（排除自身） */
    private void ensureModelIdUnique(String modelId, Long excludeId) {
        QueryWrapper<LlmModelConfig> wrapper = new QueryWrapper<>();
        wrapper.eq("model_id", modelId);
        if (excludeId != null) {
            wrapper.ne("id", excludeId);
        }
        Long count = mapper.selectCount(wrapper);
        if (count != null && count > 0) {
            throw new BusinessException("模型标识已存在：" + modelId);
        }
    }

    /** 脱敏：返回前端前把 apiKey 替换为 **** */
    private void maskApiKey(LlmModelConfig entity) {
        if (entity.getApiKey() != null && !entity.getApiKey().isEmpty()) {
            entity.setApiKey(MASKED_API_KEY);
        }
    }

    /** categoryId 可空；非空则校验分类存在，不存在抛 400 */
    private Long validateCategoryId(Long categoryId) {
        if (categoryId == null) return null;
        SysCategory c = categoryMapper.selectById(categoryId);
        if (c == null) throw new BusinessException(400, "分类不存在，categoryId=" + categoryId);
        return categoryId;
    }

    private void fillCategoryName(LlmModelConfig m) {
        if (m.getCategoryId() == null) return;
        SysCategory c = categoryMapper.selectById(m.getCategoryId());
        if (c != null) m.setCategoryName(c.getName());
    }

    private void fillCategoryName(List<LlmModelConfig> list) {
        for (LlmModelConfig m : list) fillCategoryName(m);
    }
}
