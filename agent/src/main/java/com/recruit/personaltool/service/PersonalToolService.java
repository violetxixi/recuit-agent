package com.recruit.personaltool.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.llm.service.AesEncryptor;
import com.recruit.personaltool.config.PersonalToolProperties;
import com.recruit.personaltool.dto.ParamDefinition;
import com.recruit.personaltool.dto.PersonalToolSaveRequest;
import com.recruit.personaltool.dto.PersonalToolVO;
import com.recruit.personaltool.entity.PersonalMcpTool;
import com.recruit.personaltool.entity.PersonalTool;
import com.recruit.personaltool.mapper.PersonalToolMapper;
import com.recruit.personaltool.support.ParamValidator;
import com.recruit.personaltool.support.PersonalToolDispatcher;
import com.recruit.personaltool.support.PersonalToolRegistry;
import com.recruit.tool.support.AgentToolCatalog;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 个人工具配置服务。
 * <p>
 * 职责：
 * <ul>
 *   <li>工具 CRUD（严格按用户隔离，ROOT 无越权权限）；</li>
 *   <li>保存前校验：编码规范、编码不占用系统内置工具名、类型配置完整、MCP 远端工具已发现；</li>
 *   <li>凭据 AES/GCM 加密存储，返回前端只给 ****；</li>
 *   <li>测试调用走统一调度层（跳过确认门禁，方便保存前验证）。</li>
 * </ul>
 */
@Service
public class PersonalToolService {

    /** 工具编码：小写字母开头，只含小写字母/数字/下划线，长度 2~50 */
    private static final Pattern CODE_PATTERN = Pattern.compile("^[a-z][a-z0-9_]{1,49}$");
    private static final Set<String> TOOL_TYPES = Set.of("HTTP", "MCP", "FUNCTION");
    private static final Set<String> HTTP_METHODS = Set.of(
            "GET", "POST", "PUT", "DELETE", "PATCH", "HEAD");
    private static final Set<String> AUTH_TYPES = Set.of(
            "NONE", "BEARER", "API_KEY", "BASIC", "OAUTH2");
    private static final String MASK = "****";

    private final PersonalToolMapper mapper;
    private final PersonalMcpServerService mcpServerService;
    private final ParamValidator paramValidator;
    private final PersonalToolDispatcher dispatcher;
    private final PersonalToolRegistry registry;
    private final AesEncryptor aesEncryptor;
    private final ObjectMapper objectMapper;
    private final PersonalToolProperties properties;

    public PersonalToolService(PersonalToolMapper mapper,
                               PersonalMcpServerService mcpServerService,
                               ParamValidator paramValidator,
                               PersonalToolDispatcher dispatcher,
                               PersonalToolRegistry registry,
                               AesEncryptor aesEncryptor,
                               ObjectMapper objectMapper,
                               PersonalToolProperties properties) {
        this.mapper = mapper;
        this.mcpServerService = mcpServerService;
        this.paramValidator = paramValidator;
        this.dispatcher = dispatcher;
        this.registry = registry;
        this.aesEncryptor = aesEncryptor;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    // ==================== 查询 ====================

    /** 当前用户全部个人工具（按更新时间倒序） */
    public List<PersonalToolVO> list() {
        Long userId = currentUserId();
        QueryWrapper<PersonalTool> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId).orderByDesc("update_time").orderByDesc("id");
        List<PersonalTool> tools = mapper.selectList(wrapper);
        List<PersonalToolVO> result = new ArrayList<>();
        if (tools != null) {
            for (PersonalTool tool : tools) {
                result.add(toVO(tool));
            }
        }
        return result;
    }

    /** 工具详情（非本人 403） */
    public PersonalToolVO get(Long id) {
        return toVO(requireOwned(id));
    }

    // ==================== 新增 / 编辑 / 删除 ====================

    /** 新增个人工具 */
    public PersonalToolVO create(PersonalToolSaveRequest request) {
        Long userId = currentUserId();
        String code = validateCode(request.getToolCode());
        if (AgentToolCatalog.codes().contains(code)) {
            throw new BusinessException("工具编码与系统内置工具冲突：" + code);
        }
        String name = requireName(request.getToolName());
        String type = validateType(request.getToolType());
        checkCodeUnique(userId, code, null);
        checkQuota(userId);

        Map<String, Object> config = normalizeConfig(request.getConfig());
        PersonalMcpTool remote = null;
        if ("MCP".equals(type)) {
            remote = validateMcpConfig(config, userId);
        } else {
            validateConfig(type, config);
        }
        List<ParamDefinition> definitions = normalizeDefinitions(request.getParams());
        // MCP 工具未手工填参数时，自动从远端 inputSchema 推导，减少配置成本
        if (remote != null && definitions.isEmpty()) {
            definitions = paramValidator.fromJsonSchema(remote.getInputSchema());
        }
        paramValidator.validateDefinitions(definitions);

        PersonalTool tool = new PersonalTool();
        tool.setUserId(userId);
        tool.setToolCode(code);
        tool.setToolName(name);
        tool.setToolType(type);
        tool.setDescription(truncate(request.getDescription(), 500));
        tool.setParamSchema(paramValidator.write(definitions));
        tool.setConfigJson(writeConfig(config));
        applySecret(tool, request.getSecret(), true);
        tool.setEnabled(request.getEnabled() == null || request.getEnabled() ? 1 : 0);
        tool.setNeedConfirm(request.getNeedConfirm() != null && request.getNeedConfirm() ? 1 : 0);
        tool.setTimeoutMs(resolveTimeout(request.getTimeoutMs()));
        mapper.insert(tool);
        registry.invalidate(userId);
        return toVO(tool);
    }

    /** 编辑个人工具；secret 留空或 **** 表示不修改 */
    public PersonalToolVO update(Long id, PersonalToolSaveRequest request) {
        PersonalTool tool = requireOwned(id);
        Long userId = tool.getUserId();

        String code = validateCode(request.getToolCode());
        if (!code.equals(tool.getToolCode())) {
            if (AgentToolCatalog.codes().contains(code)) {
                throw new BusinessException("工具编码与系统内置工具冲突：" + code);
            }
            checkCodeUnique(userId, code, id);
        }
        String name = requireName(request.getToolName());
        String type = validateType(request.getToolType());

        Map<String, Object> config = normalizeConfig(request.getConfig());
        PersonalMcpTool remote = null;
        if ("MCP".equals(type)) {
            remote = validateMcpConfig(config, userId);
        } else {
            validateConfig(type, config);
        }
        List<ParamDefinition> definitions = normalizeDefinitions(request.getParams());
        if (remote != null && definitions.isEmpty()) {
            definitions = paramValidator.fromJsonSchema(remote.getInputSchema());
        }
        paramValidator.validateDefinitions(definitions);

        tool.setToolCode(code);
        tool.setToolName(name);
        tool.setToolType(type);
        tool.setDescription(truncate(request.getDescription(), 500));
        tool.setParamSchema(paramValidator.write(definitions));
        tool.setConfigJson(writeConfig(config));
        applySecret(tool, request.getSecret(), false);
        if (request.getEnabled() != null) {
            tool.setEnabled(request.getEnabled() ? 1 : 0);
        }
        if (request.getNeedConfirm() != null) {
            tool.setNeedConfirm(request.getNeedConfirm() ? 1 : 0);
        }
        if (request.getTimeoutMs() != null) {
            tool.setTimeoutMs(resolveTimeout(request.getTimeoutMs()));
        }
        mapper.updateById(tool);
        registry.invalidate(userId);
        return toVO(tool);
    }

    /** 删除个人工具（调用日志保留用于审计） */
    public void delete(Long id) {
        PersonalTool tool = requireOwned(id);
        mapper.deleteById(id);
        registry.invalidate(tool.getUserId());
    }

    /** 启用/停用 */
    public PersonalToolVO setEnabled(Long id, boolean enabled) {
        PersonalTool tool = requireOwned(id);
        tool.setEnabled(enabled ? 1 : 0);
        mapper.updateById(tool);
        registry.invalidate(tool.getUserId());
        return toVO(tool);
    }

    /**
     * 测试调用：跳过确认门禁与启用校验，真实执行一次外部调用。
     *
     * @return 统一 JSON（success/data 或 success/message）解析后的结构
     */
    public Object test(Long id, Map<String, Object> args) {
        PersonalTool tool = requireOwned(id);
        String json = dispatcher.executeForTest(tool, args);
        try {
            return objectMapper.readValue(json, Object.class);
        } catch (Exception e) {
            return json;
        }
    }

    // ==================== 校验 ====================

    /** HTTP 工具配置校验 */
    private void validateConfig(String type, Map<String, Object> config) {
        if ("HTTP".equals(type)) {
            String url = str(config.get("url"));
            if (url == null) {
                throw new BusinessException("HTTP 工具必须配置接口地址");
            }
            String lower = url.toLowerCase(Locale.ROOT);
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
                throw new BusinessException("接口地址必须以 http:// 或 https:// 开头");
            }
            String method = str(config.get("method"));
            if (method != null && !HTTP_METHODS.contains(method.toUpperCase(Locale.ROOT))) {
                throw new BusinessException("不支持的 HTTP 方法：" + method);
            }
            String authType = config.get("authType") == null ? "NONE"
                    : String.valueOf(config.get("authType")).trim().toUpperCase(Locale.ROOT);
            if (!AUTH_TYPES.contains(authType)) {
                throw new BusinessException("不支持的鉴权方式：" + config.get("authType"));
            }
            if ("OAUTH2".equals(authType)) {
                if (str(config.get("tokenUrl")) == null) {
                    throw new BusinessException("OAuth2 鉴权必须配置 tokenUrl");
                }
                if (str(config.get("clientId")) == null) {
                    throw new BusinessException("OAuth2 鉴权必须配置 clientId");
                }
            }
            if ("BASIC".equals(authType) && str(config.get("clientId")) == null) {
                throw new BusinessException("Basic 鉴权必须配置 clientId");
            }
            Object responseMode = config.get("responseMode");
            if (responseMode != null) {
                String mode = String.valueOf(responseMode).toUpperCase(Locale.ROOT);
                if (!"JSON".equals(mode) && !"TEXT".equals(mode)) {
                    throw new BusinessException("响应解析方式只支持 JSON 或 TEXT");
                }
            }
            requireMapIfPresent(config, "headers");
            requireMapIfPresent(config, "query");
            return;
        }
        if ("FUNCTION".equals(type)) {
            if (str(config.get("template")) == null) {
                throw new BusinessException("自定义函数必须配置执行模板");
            }
            Object resultMode = config.get("resultMode");
            if (resultMode != null) {
                String mode = String.valueOf(resultMode).toUpperCase(Locale.ROOT);
                if (!"JSON".equals(mode) && !"TEXT".equals(mode)) {
                    throw new BusinessException("返回值类型只支持 JSON 或 TEXT");
                }
            }
            return;
        }
        throw new BusinessException("不支持的工具类型：" + type);
    }

    /** MCP 工具配置校验：服务器归属 + 远端工具已发现并启用 */
    private PersonalMcpTool validateMcpConfig(Map<String, Object> config, Long userId) {
        Long serverId = asLong(config.get("serverId"));
        if (serverId == null) {
            throw new BusinessException("MCP 工具必须选择服务器");
        }
        String remoteTool = str(config.get("remoteTool"));
        if (remoteTool == null) {
            throw new BusinessException("MCP 工具必须选择远端工具");
        }
        config.put("serverId", serverId);
        config.put("remoteTool", remoteTool);
        return mcpServerService.requireDiscoveredTool(userId, serverId, remoteTool);
    }

    private void requireMapIfPresent(Map<String, Object> config, String key) {
        Object value = config.get(key);
        if (value != null && !(value instanceof Map<?, ?>)) {
            throw new BusinessException("配置项 " + key + " 必须是 JSON 对象");
        }
    }

    private String validateCode(String code) {
        if (code == null || code.isBlank()) {
            throw new BusinessException("工具编码不能为空");
        }
        String trimmed = code.trim();
        if (!CODE_PATTERN.matcher(trimmed).matches()) {
            throw new BusinessException("工具编码不合法：需小写字母开头，只含小写字母、数字、下划线，长度 2~50");
        }
        return trimmed;
    }

    private String validateType(String type) {
        if (type == null || type.isBlank()) {
            throw new BusinessException("工具类型不能为空");
        }
        String normalized = type.trim().toUpperCase(Locale.ROOT);
        if (!TOOL_TYPES.contains(normalized)) {
            throw new BusinessException("不支持的工具类型：" + type);
        }
        return normalized;
    }

    private String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new BusinessException("工具名称不能为空");
        }
        String trimmed = name.trim();
        if (trimmed.length() > 100) {
            throw new BusinessException("工具名称不能超过 100 个字符");
        }
        return trimmed;
    }

    private void checkCodeUnique(Long userId, String code, Long excludeId) {
        QueryWrapper<PersonalTool> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId).eq("tool_code", code);
        if (excludeId != null) {
            wrapper.ne("id", excludeId);
        }
        Long count = mapper.selectCount(wrapper);
        if (count != null && count > 0) {
            throw new BusinessException("工具编码已存在：" + code);
        }
    }

    private void checkQuota(Long userId) {
        QueryWrapper<PersonalTool> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId);
        Long count = mapper.selectCount(wrapper);
        if (count != null && count >= properties.getMaxToolsPerUser()) {
            throw new BusinessException("个人工具数量已达上限（" + properties.getMaxToolsPerUser() + " 个）");
        }
    }

    /** 参数定义归一化：null 视为空列表 */
    private List<ParamDefinition> normalizeDefinitions(List<ParamDefinition> definitions) {
        return definitions == null ? new ArrayList<>() : new ArrayList<>(definitions);
    }

    private Map<String, Object> normalizeConfig(Map<String, Object> config) {
        return config == null ? new LinkedHashMap<>() : new LinkedHashMap<>(config);
    }

    /** 凭据处理：新建时加密；编辑时留空/**** 保留原值 */
    private void applySecret(PersonalTool tool, String secret, boolean creating) {
        if (secret != null && !secret.isBlank() && !MASK.equals(secret)) {
            tool.setSecretCipher(aesEncryptor.encrypt(secret));
        } else if (creating) {
            tool.setSecretCipher("");
        }
    }

    private Integer resolveTimeout(Integer timeoutMs) {
        int value = timeoutMs == null ? properties.getDefaultTimeoutMs() : timeoutMs;
        return Math.max(1000, Math.min(value, properties.getMaxTimeoutMs()));
    }

    private String writeConfig(Map<String, Object> config) {
        try {
            return objectMapper.writeValueAsString(config);
        } catch (Exception e) {
            throw new BusinessException("工具配置序列化失败：" + e.getMessage());
        }
    }

    // ==================== 归属 / 转换 ====================

    private PersonalTool requireOwned(Long id) {
        if (id == null) {
            throw new BusinessException("工具 id 不能为空");
        }
        PersonalTool tool = mapper.selectById(id);
        if (tool == null) {
            throw new BusinessException(404, "个人工具不存在");
        }
        Long userId = currentUserId();
        if (!userId.equals(tool.getUserId())) {
            throw new BusinessException(403, "无权访问他人的个人工具");
        }
        return tool;
    }

    private PersonalToolVO toVO(PersonalTool tool) {
        PersonalToolVO vo = new PersonalToolVO();
        vo.setId(tool.getId());
        vo.setToolCode(tool.getToolCode());
        vo.setToolName(tool.getToolName());
        vo.setToolType(tool.getToolType());
        vo.setDescription(tool.getDescription());
        vo.setParams(paramValidator.parse(tool.getParamSchema()));
        vo.setConfig(parseConfig(tool.getConfigJson()));
        boolean hasSecret = tool.getSecretCipher() != null && !tool.getSecretCipher().isBlank();
        vo.setHasSecret(hasSecret);
        vo.setSecretMasked(hasSecret ? MASK : "");
        vo.setEnabled(Integer.valueOf(1).equals(tool.getEnabled()));
        vo.setNeedConfirm(Integer.valueOf(1).equals(tool.getNeedConfirm()));
        vo.setTimeoutMs(tool.getTimeoutMs());
        vo.setCallCount(tool.getCallCount());
        vo.setLastCallTime(tool.getLastCallTime());
        vo.setLastCallSuccess(tool.getLastCallSuccess() == null
                ? null : Integer.valueOf(1).equals(tool.getLastCallSuccess()));
        vo.setCreateTime(tool.getCreateTime());
        vo.setUpdateTime(tool.getUpdateTime());
        return vo;
    }

    private Map<String, Object> parseConfig(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> config = objectMapper.readValue(
                    json, new TypeReference<Map<String, Object>>() { });
            return config == null ? new LinkedHashMap<>() : config;
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private Long currentUserId() {
        Long userId = CurrentUserHolder.getUserId();
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        return userId;
    }

    private Long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private String str(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    /** 描述截断：null 转空串，保证编辑时能真正清空原描述 */
    private String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() <= max ? flat : flat.substring(0, max);
    }
}
