package com.recruit.personaltool.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 个人工具定义，对应表 personal_tool。
 * <p>
 * 三类工具共用一张表，通过 {@code toolType} 区分：
 * <ul>
 *   <li>{@code HTTP}：外部项目 API 接口调用（配置存 {@code configJson}）；</li>
 *   <li>{@code MCP}：调用已登记 MCP 服务器上的远端工具；</li>
 *   <li>{@code FUNCTION}：受限表达式 DSL 定义的自定义函数。</li>
 * </ul>
 * 所有查询/操作都必须带 {@code userId} 条件，严格按用户隔离。
 */
@TableName("personal_tool")
public class PersonalTool {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属用户 id */
    private Long userId;

    /** 工具编码：Agent 调用名，同时作为工具唯一标识（用户内唯一） */
    private String toolCode;

    /** 工具名称（展示用） */
    private String toolName;

    /** 工具类型：HTTP / MCP / FUNCTION */
    private String toolType;

    /** 工具描述：会下发给模型，帮助其判断何时调用 */
    private String description;

    /** 参数定义 JSON 数组，元素结构见 ParamDefinition */
    private String paramSchema;

    /** 类型相关配置 JSON（HTTP 的地址/请求头/鉴权，MCP 的 serverId，FUNCTION 的模板等） */
    private String configJson;

    /** AES/GCM 加密后的凭据（API Key / Bearer Token / client_secret），禁止明文落库 */
    private String secretCipher;

    /** 是否启用：1 启用 0 停用 */
    private Integer enabled;

    /** 是否写操作需用户确认：1 是 0 否 */
    private Integer needConfirm;

    /** 单次调用超时（毫秒） */
    private Integer timeoutMs;

    /** 累计调用次数 */
    private Long callCount;

    /** 最近一次调用时间 */
    private LocalDateTime lastCallTime;

    /** 最近一次调用是否成功：1 成功 0 失败 */
    private Integer lastCallSuccess;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getToolCode() { return toolCode; }
    public void setToolCode(String toolCode) { this.toolCode = toolCode; }

    public String getToolName() { return toolName; }
    public void setToolName(String toolName) { this.toolName = toolName; }

    public String getToolType() { return toolType; }
    public void setToolType(String toolType) { this.toolType = toolType; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getParamSchema() { return paramSchema; }
    public void setParamSchema(String paramSchema) { this.paramSchema = paramSchema; }

    public String getConfigJson() { return configJson; }
    public void setConfigJson(String configJson) { this.configJson = configJson; }

    public String getSecretCipher() { return secretCipher; }
    public void setSecretCipher(String secretCipher) { this.secretCipher = secretCipher; }

    public Integer getEnabled() { return enabled; }
    public void setEnabled(Integer enabled) { this.enabled = enabled; }

    public Integer getNeedConfirm() { return needConfirm; }
    public void setNeedConfirm(Integer needConfirm) { this.needConfirm = needConfirm; }

    public Integer getTimeoutMs() { return timeoutMs; }
    public void setTimeoutMs(Integer timeoutMs) { this.timeoutMs = timeoutMs; }

    public Long getCallCount() { return callCount; }
    public void setCallCount(Long callCount) { this.callCount = callCount; }

    public LocalDateTime getLastCallTime() { return lastCallTime; }
    public void setLastCallTime(LocalDateTime lastCallTime) { this.lastCallTime = lastCallTime; }

    public Integer getLastCallSuccess() { return lastCallSuccess; }
    public void setLastCallSuccess(Integer lastCallSuccess) { this.lastCallSuccess = lastCallSuccess; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
