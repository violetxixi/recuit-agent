package com.recruit.memory.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * Agent 分层记忆实体，对应表 agent_memory。
 * <p>
 * 三层记忆共用一张表，通过 {@code memoryType} 区分：
 * <ul>
 *   <li>{@code SHORT_TERM}：短期对话上下文记忆，每轮对话结束后写入一条，
 *       按 {@code sessionId} 归组，只保留最近 N 轮（默认 20 轮）；</li>
 *   <li>{@code LONG_TERM}：长期用户偏好记忆（"以后都用中文回答"这类要求），
 *       非永久记录 90 天未访问会被清理；</li>
 *   <li>{@code KEY_FACT}：关键信息提取记忆（姓名/邮箱/手机号/岗位/公司等事实）。</li>
 * </ul>
 * {@code permanent=1} 表示用户手动标记为永久保留，清理任务不会删除它。
 */
@TableName("agent_memory")
public class AgentMemory {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属用户 id，所有查询/操作都必须带此条件，避免越权 */
    private Long userId;

    /** 关联会话 id；短期记忆按会话组织，长期/关键信息为空表示跨会话通用 */
    private Long sessionId;

    /** 记忆类型：SHORT_TERM / LONG_TERM / KEY_FACT */
    private String memoryType;

    /** 记忆内容（对话轮次摘要 / 偏好句子 / 事实条目） */
    private String content;

    /** 关键词，逗号分隔，用于生成前的相关性检索 */
    private String keywords;

    /** 重要度 1-5，越大越优先注入提示词 */
    private Integer importance;

    /** 是否永久保留：1 是，0 否（不参与 90 天过期清理） */
    private Integer permanent;

    /** 被检索注入的次数 */
    private Integer accessCount;

    /** 最近一次被检索/访问时间（"90 天未访问"的判断依据） */
    private LocalDateTime lastAccessTime;

    /** 过期时间：非永久长期记忆 = 最近访问 + 90 天；永久记忆为空 */
    private LocalDateTime expireTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public Long getSessionId() { return sessionId; }
    public void setSessionId(Long sessionId) { this.sessionId = sessionId; }

    public String getMemoryType() { return memoryType; }
    public void setMemoryType(String memoryType) { this.memoryType = memoryType; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public String getKeywords() { return keywords; }
    public void setKeywords(String keywords) { this.keywords = keywords; }

    public Integer getImportance() { return importance; }
    public void setImportance(Integer importance) { this.importance = importance; }

    public Integer getPermanent() { return permanent; }
    public void setPermanent(Integer permanent) { this.permanent = permanent; }

    public Integer getAccessCount() { return accessCount; }
    public void setAccessCount(Integer accessCount) { this.accessCount = accessCount; }

    public LocalDateTime getLastAccessTime() { return lastAccessTime; }
    public void setLastAccessTime(LocalDateTime lastAccessTime) { this.lastAccessTime = lastAccessTime; }

    public LocalDateTime getExpireTime() { return expireTime; }
    public void setExpireTime(LocalDateTime expireTime) { this.expireTime = expireTime; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
