package com.recruit.personaltool.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.llm.service.AesEncryptor;
import com.recruit.personaltool.dto.PersonalMcpServerSaveRequest;
import com.recruit.personaltool.dto.PersonalMcpServerVO;
import com.recruit.personaltool.dto.PersonalMcpToolVO;
import com.recruit.personaltool.entity.PersonalMcpServer;
import com.recruit.personaltool.entity.PersonalMcpTool;
import com.recruit.personaltool.entity.PersonalTool;
import com.recruit.personaltool.mapper.PersonalMcpServerMapper;
import com.recruit.personaltool.mapper.PersonalMcpToolMapper;
import com.recruit.personaltool.mapper.PersonalToolMapper;
import com.recruit.personaltool.support.McpJsonRpcClient;
import com.recruit.personaltool.support.McpServerConnection;
import com.recruit.personaltool.support.McpServerInfo;
import com.recruit.personaltool.support.McpToolDefinition;
import com.recruit.personaltool.support.OutboundUrlGuard;
import com.recruit.personaltool.support.PersonalToolRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * MCP 服务器连接管理服务。
 * <p>
 * 职责：
 * <ul>
 *   <li>服务器配置 CRUD（严格按用户隔离，ROOT 无越权权限）；</li>
 *   <li>连通性测试（initialize）与工具发现（tools/list 后 upsert 快照）；</li>
 *   <li>为调度层提供已解密、已校验归属的连接信息；</li>
 *   <li>删除前检查是否仍被个人工具引用，避免产生悬空配置。</li>
 * </ul>
 * 凭据使用 AES/GCM 加密存储，返回前端只给 **** 占位符。
 */
@Service
public class PersonalMcpServerService {

    private static final Logger log = LoggerFactory.getLogger(PersonalMcpServerService.class);

    private static final String DEFAULT_TRANSPORT = "STREAMABLE_HTTP";
    private static final String DEFAULT_AUTH_HEADER = "X-API-Key";
    private static final String MASK = "****";
    private static final Set<String> AUTH_TYPES = Set.of("NONE", "BEARER", "API_KEY");
    private static final int MAX_ERROR_CHARS = 500;

    private final PersonalMcpServerMapper serverMapper;
    private final PersonalMcpToolMapper toolMapper;
    private final PersonalToolMapper personalToolMapper;
    private final AesEncryptor aesEncryptor;
    private final ObjectMapper objectMapper;
    private final McpJsonRpcClient client;
    private final OutboundUrlGuard urlGuard;
    private final PersonalToolRegistry registry;

    public PersonalMcpServerService(PersonalMcpServerMapper serverMapper,
                                    PersonalMcpToolMapper toolMapper,
                                    PersonalToolMapper personalToolMapper,
                                    AesEncryptor aesEncryptor,
                                    ObjectMapper objectMapper,
                                    McpJsonRpcClient client,
                                    OutboundUrlGuard urlGuard,
                                    PersonalToolRegistry registry) {
        this.serverMapper = serverMapper;
        this.toolMapper = toolMapper;
        this.personalToolMapper = personalToolMapper;
        this.aesEncryptor = aesEncryptor;
        this.objectMapper = objectMapper;
        this.client = client;
        this.urlGuard = urlGuard;
        this.registry = registry;
    }

    // ==================== 配置 CRUD ====================

    /** 当前用户的全部 MCP 服务器（按创建时间倒序） */
    public List<PersonalMcpServerVO> list() {
        Long userId = currentUserId();
        QueryWrapper<PersonalMcpServer> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId).orderByDesc("id");
        List<PersonalMcpServer> servers = serverMapper.selectList(wrapper);
        List<PersonalMcpServerVO> result = new ArrayList<>();
        if (servers != null) {
            for (PersonalMcpServer server : servers) {
                result.add(toVO(server));
            }
        }
        return result;
    }

    /** 服务器详情（非本人 403） */
    public PersonalMcpServerVO get(Long id) {
        return toVO(requireOwned(id));
    }

    /** 新增服务器 */
    public PersonalMcpServerVO create(PersonalMcpServerSaveRequest request) {
        Long userId = currentUserId();
        String name = requireName(request.getServerName());
        checkNameUnique(userId, name, null);
        urlGuard.validate(request.getEndpointUrl());

        PersonalMcpServer server = new PersonalMcpServer();
        server.setUserId(userId);
        server.setServerName(name);
        server.setEndpointUrl(request.getEndpointUrl().trim());
        server.setTransport(DEFAULT_TRANSPORT);
        applyAuth(server, request);
        server.setEnabled(request.getEnabled() == null || request.getEnabled() ? 1 : 0);
        server.setStatus("UNKNOWN");
        serverMapper.insert(server);
        registry.invalidateAll();
        return toVO(server);
    }

    /** 编辑服务器；secret 留空或 **** 表示不修改 */
    public PersonalMcpServerVO update(Long id, PersonalMcpServerSaveRequest request) {
        PersonalMcpServer server = requireOwned(id);
        Long userId = server.getUserId();
        String name = requireName(request.getServerName());
        checkNameUnique(userId, name, id);
        urlGuard.validate(request.getEndpointUrl());

        server.setServerName(name);
        server.setEndpointUrl(request.getEndpointUrl().trim());
        server.setTransport(DEFAULT_TRANSPORT);
        applyAuth(server, request);
        if (request.getEnabled() != null) {
            server.setEnabled(request.getEnabled() ? 1 : 0);
        }
        // 配置变更后旧会话可能已失效：清空远端信息并重置状态
        server.setStatus("UNKNOWN");
        server.setRemoteServerName("");
        server.setRemoteServerVersion("");
        server.setProtocolVersion("");
        server.setLastError("");
        serverMapper.updateById(server);
        client.invalidate(id);
        registry.invalidateAll();
        return toVO(server);
    }

    /** 删除服务器：仍被个人工具引用时拒绝，避免产生悬空配置 */
    public void delete(Long id) {
        PersonalMcpServer server = requireOwned(id);
        List<String> referenced = referencedToolNames(server);
        if (!referenced.isEmpty()) {
            throw new BusinessException("该 MCP 服务器仍被个人工具引用："
                    + String.join("、", referenced) + "，请先修改或删除这些工具");
        }
        QueryWrapper<PersonalMcpTool> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", server.getUserId()).eq("server_id", id);
        toolMapper.delete(wrapper);
        serverMapper.deleteById(id);
        client.invalidate(id);
        registry.invalidateAll();
    }

    /** 启用/停用服务器 */
    public PersonalMcpServerVO setEnabled(Long id, boolean enabled) {
        PersonalMcpServer server = requireOwned(id);
        server.setEnabled(enabled ? 1 : 0);
        serverMapper.updateById(server);
        client.invalidate(id);
        registry.invalidateAll();
        return toVO(server);
    }

    // ==================== 连通性 / 工具发现 ====================

    /** 测试连接：失败时记录 ERROR 状态并把可读原因抛给前端 */
    public McpServerInfo test(Long id) {
        PersonalMcpServer server = requireOwned(id);
        McpServerConnection connection = toConnection(server);
        try {
            McpServerInfo info = client.initialize(connection);
            markConnected(server, info);
            return info;
        } catch (RuntimeException e) {
            markError(server, e.getMessage());
            if (e instanceof BusinessException businessException) {
                throw businessException;
            }
            throw new BusinessException("MCP 连接失败：" + safeMessage(e));
        }
    }

    /** 同步远端工具列表（upsert 快照，保留已有工具的启用状态） */
    public List<PersonalMcpToolVO> discover(Long id) {
        PersonalMcpServer server = requireOwned(id);
        if (!Integer.valueOf(1).equals(server.getEnabled())) {
            throw new BusinessException("请先启用该 MCP 服务器");
        }
        McpServerConnection connection = toConnection(server);
        List<McpToolDefinition> remote;
        try {
            McpServerInfo info = client.initialize(connection);
            markConnected(server, info);
            remote = client.listTools(connection);
        } catch (RuntimeException e) {
            markError(server, e.getMessage());
            if (e instanceof BusinessException businessException) {
                throw businessException;
            }
            throw new BusinessException("MCP 工具同步失败：" + safeMessage(e));
        }

        QueryWrapper<PersonalMcpTool> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", server.getUserId()).eq("server_id", id);
        List<PersonalMcpTool> existing = toolMapper.selectList(wrapper);
        Map<String, PersonalMcpTool> byName = new LinkedHashMap<>();
        if (existing != null) {
            for (PersonalMcpTool tool : existing) {
                byName.put(tool.getName(), tool);
            }
        }
        LocalDateTime now = LocalDateTime.now();
        for (McpToolDefinition definition : remote) {
            if (definition.name() == null || definition.name().isBlank()) {
                continue;
            }
            PersonalMcpTool tool = byName.get(definition.name());
            if (tool == null) {
                tool = new PersonalMcpTool();
                tool.setUserId(server.getUserId());
                tool.setServerId(id);
                tool.setName(definition.name());
                tool.setDescription(truncate(definition.description(), 500));
                tool.setInputSchema(definition.inputSchema());
                tool.setEnabled(1);
                tool.setLastSyncTime(now);
                toolMapper.insert(tool);
            } else {
                tool.setDescription(truncate(definition.description(), 500));
                tool.setInputSchema(definition.inputSchema());
                tool.setLastSyncTime(now);
                toolMapper.updateById(tool);
            }
        }
        return listTools(id);
    }

    /** 某服务器下已发现的工具（非本人 403） */
    public List<PersonalMcpToolVO> listTools(Long serverId) {
        PersonalMcpServer server = requireOwned(serverId);
        QueryWrapper<PersonalMcpTool> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", server.getUserId())
                .eq("server_id", serverId)
                .orderByAsc("name");
        List<PersonalMcpTool> tools = toolMapper.selectList(wrapper);
        List<PersonalMcpToolVO> result = new ArrayList<>();
        if (tools != null) {
            for (PersonalMcpTool tool : tools) {
                result.add(toToolVO(tool));
            }
        }
        return result;
    }

    /** 启用/停用某个远端工具 */
    public PersonalMcpToolVO setToolEnabled(Long serverId, Long toolId, boolean enabled) {
        PersonalMcpServer server = requireOwned(serverId);
        PersonalMcpTool tool = toolMapper.selectById(toolId);
        if (tool == null) {
            throw new BusinessException(404, "MCP 工具不存在");
        }
        if (!server.getUserId().equals(tool.getUserId()) || !serverId.equals(tool.getServerId())) {
            throw new BusinessException(403, "无权操作他人的 MCP 工具");
        }
        tool.setEnabled(enabled ? 1 : 0);
        toolMapper.updateById(tool);
        registry.invalidateAll();
        return toToolVO(tool);
    }

    // ==================== 供调度层使用 ====================

    /**
     * 获取服务器连接信息（解密凭据）。
     * <p>
     * 严格校验归属与启用状态；MCP 工具执行前由调度层调用。
     */
    public McpServerConnection getConnection(Long userId, Long serverId) {
        PersonalMcpServer server = serverMapper.selectById(serverId);
        if (server == null) {
            throw new BusinessException("MCP 服务器不存在");
        }
        if (userId == null || !userId.equals(server.getUserId())) {
            throw new BusinessException(403, "无权访问他人的 MCP 服务器");
        }
        if (!Integer.valueOf(1).equals(server.getEnabled())) {
            throw new BusinessException("MCP 服务器已停用：" + server.getServerName());
        }
        return toConnection(server);
    }

    /** 创建/编辑 MCP 个人工具时校验：远端工具必须已发现且启用 */
    public PersonalMcpTool requireDiscoveredTool(Long userId, Long serverId, String toolName) {
        PersonalMcpServer server = serverMapper.selectById(serverId);
        if (server == null) {
            throw new BusinessException("MCP 服务器不存在");
        }
        if (userId == null || !userId.equals(server.getUserId())) {
            throw new BusinessException(403, "无权使用他人的 MCP 服务器");
        }
        QueryWrapper<PersonalMcpTool> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId).eq("server_id", serverId).eq("name", toolName);
        PersonalMcpTool tool = toolMapper.selectOne(wrapper);
        if (tool == null) {
            throw new BusinessException("MCP 工具不存在，请先在服务器上「同步工具」");
        }
        if (!Integer.valueOf(1).equals(tool.getEnabled())) {
            throw new BusinessException("MCP 工具已停用：" + toolName);
        }
        return tool;
    }

    // ==================== 内部辅助 ====================

    /** 解密凭据并构造连接信息 */
    private McpServerConnection toConnection(PersonalMcpServer server) {
        String secret = "";
        if (server.getSecretCipher() != null && !server.getSecretCipher().isBlank()) {
            try {
                secret = aesEncryptor.decrypt(server.getSecretCipher());
            } catch (RuntimeException e) {
                throw new BusinessException("MCP 凭据解密失败，请重新填写鉴权凭据");
            }
        }
        return new McpServerConnection(server.getId(), server.getEndpointUrl(),
                server.getAuthType(), server.getAuthHeader(), secret);
    }

    /** 解析并校验鉴权配置；secret 为 **** 时保留原密文 */
    private void applyAuth(PersonalMcpServer server, PersonalMcpServerSaveRequest request) {
        String authType = request.getAuthType() == null || request.getAuthType().isBlank()
                ? "NONE" : request.getAuthType().trim().toUpperCase(Locale.ROOT);
        if (!AUTH_TYPES.contains(authType)) {
            throw new BusinessException("不支持的 MCP 鉴权方式：" + request.getAuthType());
        }
        String authHeader = request.getAuthHeader() == null || request.getAuthHeader().isBlank()
                ? DEFAULT_AUTH_HEADER : request.getAuthHeader().trim();
        server.setAuthType(authType);
        server.setAuthHeader(authHeader);

        String secret = request.getSecret();
        if (secret != null && !secret.isBlank() && !MASK.equals(secret)) {
            server.setSecretCipher(aesEncryptor.encrypt(secret));
        } else if (server.getSecretCipher() == null) {
            server.setSecretCipher("");
        }
        if (!"NONE".equals(authType)
                && (server.getSecretCipher() == null || server.getSecretCipher().isBlank())) {
            throw new BusinessException("请填写 MCP 鉴权凭据");
        }
    }

    private void markConnected(PersonalMcpServer server, McpServerInfo info) {
        server.setStatus("CONNECTED");
        server.setRemoteServerName(truncate(info.name(), 200));
        server.setRemoteServerVersion(truncate(info.version(), 64));
        server.setProtocolVersion(truncate(info.protocolVersion(), 32));
        server.setLastConnectTime(LocalDateTime.now());
        server.setLastError("");
        updateQuietly(server);
    }

    private void markError(PersonalMcpServer server, String error) {
        server.setStatus("ERROR");
        server.setLastError(truncate(error, MAX_ERROR_CHARS));
        updateQuietly(server);
    }

    /** 状态回写失败不影响主流程（连接结果已经拿到/异常已经明确） */
    private void updateQuietly(PersonalMcpServer server) {
        try {
            serverMapper.updateById(server);
        } catch (RuntimeException e) {
            log.warn("回写 MCP 服务器状态失败 id={}: {}", server.getId(), e.getMessage());
        }
    }

    /** 查找仍引用该服务器的个人工具名称（最多返回 3 个用于提示） */
    private List<String> referencedToolNames(PersonalMcpServer server) {
        QueryWrapper<PersonalTool> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", server.getUserId());
        List<PersonalTool> tools = personalToolMapper.selectList(wrapper);
        List<String> names = new ArrayList<>();
        if (tools == null) {
            return names;
        }
        for (PersonalTool tool : tools) {
            if (!"MCP".equalsIgnoreCase(tool.getToolType()) || tool.getConfigJson() == null) {
                continue;
            }
            try {
                Map<String, Object> config = objectMapper.readValue(
                        tool.getConfigJson(), new TypeReference<Map<String, Object>>() { });
                Object serverId = config.get("serverId");
                if (serverId != null && String.valueOf(serverId).equals(String.valueOf(server.getId()))) {
                    names.add(tool.getToolName() == null ? tool.getToolCode() : tool.getToolName());
                    if (names.size() >= 3) {
                        break;
                    }
                }
            } catch (Exception ignore) {
                // 单个工具配置损坏不影响删除校验
            }
        }
        return names;
    }

    private void checkNameUnique(Long userId, String name, Long excludeId) {
        QueryWrapper<PersonalMcpServer> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId).eq("server_name", name);
        if (excludeId != null) {
            wrapper.ne("id", excludeId);
        }
        Long count = serverMapper.selectCount(wrapper);
        if (count != null && count > 0) {
            throw new BusinessException("服务器名称已存在：" + name);
        }
    }

    private String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new BusinessException("服务器名称不能为空");
        }
        String trimmed = name.trim();
        if (trimmed.length() > 100) {
            throw new BusinessException("服务器名称不能超过 100 个字符");
        }
        return trimmed;
    }

    private PersonalMcpServer requireOwned(Long id) {
        if (id == null) {
            throw new BusinessException("服务器 id 不能为空");
        }
        PersonalMcpServer server = serverMapper.selectById(id);
        if (server == null) {
            throw new BusinessException(404, "MCP 服务器不存在");
        }
        Long userId = currentUserId();
        if (!userId.equals(server.getUserId())) {
            throw new BusinessException(403, "无权访问他人的 MCP 服务器");
        }
        return server;
    }

    private PersonalMcpServerVO toVO(PersonalMcpServer server) {
        PersonalMcpServerVO vo = new PersonalMcpServerVO();
        vo.setId(server.getId());
        vo.setServerName(server.getServerName());
        vo.setEndpointUrl(server.getEndpointUrl());
        vo.setTransport(server.getTransport());
        vo.setAuthType(server.getAuthType());
        vo.setAuthHeader(server.getAuthHeader());
        boolean hasSecret = server.getSecretCipher() != null && !server.getSecretCipher().isBlank();
        vo.setHasSecret(hasSecret);
        vo.setSecretMasked(hasSecret ? MASK : "");
        vo.setEnabled(Integer.valueOf(1).equals(server.getEnabled()));
        vo.setStatus(server.getStatus());
        vo.setRemoteServerName(server.getRemoteServerName());
        vo.setRemoteServerVersion(server.getRemoteServerVersion());
        vo.setProtocolVersion(server.getProtocolVersion());
        vo.setLastConnectTime(server.getLastConnectTime());
        vo.setLastError(server.getLastError());
        vo.setCreateTime(server.getCreateTime());
        vo.setUpdateTime(server.getUpdateTime());
        return vo;
    }

    private PersonalMcpToolVO toToolVO(PersonalMcpTool tool) {
        PersonalMcpToolVO vo = new PersonalMcpToolVO();
        vo.setId(tool.getId());
        vo.setServerId(tool.getServerId());
        vo.setName(tool.getName());
        vo.setDescription(tool.getDescription());
        vo.setEnabled(Integer.valueOf(1).equals(tool.getEnabled()));
        vo.setLastSyncTime(tool.getLastSyncTime());
        if (tool.getInputSchema() != null && !tool.getInputSchema().isBlank()) {
            try {
                vo.setInputSchema(objectMapper.readValue(tool.getInputSchema(), Object.class));
            } catch (Exception e) {
                vo.setInputSchema(null);
            }
        }
        return vo;
    }

    private Long currentUserId() {
        Long userId = CurrentUserHolder.getUserId();
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        return userId;
    }

    private String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() <= max ? flat : flat.substring(0, max);
    }

    private String safeMessage(Throwable e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : truncate(message, 200);
    }
}
