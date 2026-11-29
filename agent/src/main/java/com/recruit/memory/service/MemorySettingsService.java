package com.recruit.memory.service;

import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.memory.config.MemoryProperties;
import com.recruit.memory.dto.MemorySettingsUpdateRequest;
import com.recruit.memory.dto.MemorySettingsVO;
import com.recruit.memory.entity.MemoryConfigEntity;
import com.recruit.memory.mapper.MemoryConfigMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 记忆全局配置服务：数据库单行配置 + 内存快照，ROOT 修改后立即生效。
 * <p>
 * 设计要点：
 * <ul>
 *   <li><b>兜底</b>：表无记录 / 读取失败时回退到 application.yml 的 memory.*，记忆模块不会因配置读不到而不可用；</li>
 *   <li><b>低开销</b>：{@link #current()} 走内存快照，最多每 {@link #CACHE_MILLIS} 回源一次，
 *       多实例部署时其它实例最多延迟 60 秒看到新配置；</li>
 *   <li><b>权限</b>：只有 ROOT 可修改，普通用户只能读取当前生效参数（GET 接口）；</li>
 *   <li><b>校验</b>：所有参数在写入前做范围校验，防止把容量/超时改成 0 或负数导致行为异常。</li>
 * </ul>
 */
@Service
public class MemorySettingsService {

    private static final Logger log = LoggerFactory.getLogger(MemorySettingsService.class);

    /** 单行配置固定主键 */
    private static final Long CONFIG_ID = 1L;
    /** 快照有效期：60 秒，兼顾"运行时生效"与"避免每次对话查库" */
    private static final long CACHE_MILLIS = 60_000L;

    private final MemoryConfigMapper mapper;
    private final MemoryProperties defaults;

    /** 当前生效配置快照（volatile：对话线程读、管理线程写） */
    private volatile MemorySettingsVO snapshot;
    /** 快照生成时间（毫秒） */
    private volatile long snapshotAt;

    public MemorySettingsService(MemoryConfigMapper mapper, MemoryProperties defaults) {
        this.mapper = mapper;
        this.defaults = defaults;
    }

    /** 当前生效配置（优先数据库，读不到用 yml 兜底） */
    public MemorySettingsVO current() {
        MemorySettingsVO local = snapshot;
        if (local != null && System.currentTimeMillis() - snapshotAt < CACHE_MILLIS) {
            return local;
        }
        synchronized (this) {
            if (snapshot != null && System.currentTimeMillis() - snapshotAt < CACHE_MILLIS) {
                return snapshot;
            }
            return refresh();
        }
    }

    /**
     * ROOT 修改配置：只更新请求里非空的字段，其余保持原值。
     *
     * @return 修改后立即生效的完整配置
     */
    public MemorySettingsVO update(MemorySettingsUpdateRequest request) {
        requireRoot();
        if (request == null) {
            throw new BusinessException("配置不能为空");
        }
        validate(request);
        Long operator = CurrentUserHolder.getUserId();
        MemoryConfigEntity entity = loadEntity();
        if (entity == null) {
            entity = new MemoryConfigEntity();
            entity.setId(CONFIG_ID);
            applyDefaults(entity, defaults);
        }
        applyChanges(entity, request);
        entity.setUpdatedBy(operator);
        entity.setUpdateTime(LocalDateTime.now());
        try {
            if (mapper.selectById(CONFIG_ID) == null) {
                mapper.insert(entity);
            } else {
                mapper.updateById(entity);
            }
        } catch (DataAccessException e) {
            log.error("保存记忆配置失败 operator={}", operator, e);
            throw new BusinessException("保存记忆配置失败，请稍后重试");
        }
        MemorySettingsVO updated = MemorySettingsVO.fromEntity(entity, defaults);
        snapshot = updated;
        snapshotAt = System.currentTimeMillis();
        log.info("记忆配置已更新 operator={}, rounds={}, ttl={}min, threshold={}",
                operator, updated.getShortTermRounds(), updated.getShortTermTtlMinutes(),
                updated.getRetrievalThreshold());
        return updated;
    }

    /** 强制刷新快照（测试或多实例手工同步用） */
    public synchronized MemorySettingsVO refresh() {
        MemorySettingsVO resolved = MemorySettingsVO.fromEntity(loadEntity(), defaults);
        snapshot = resolved;
        snapshotAt = System.currentTimeMillis();
        return resolved;
    }

    /** 读取数据库配置；表不存在或读取异常时返回 null（由调用方回退 yml） */
    private MemoryConfigEntity loadEntity() {
        try {
            return mapper.selectById(CONFIG_ID);
        } catch (RuntimeException e) {
            log.warn("读取记忆配置失败，暂用 yml 默认值: {}", e.getMessage());
            return null;
        }
    }

    private void requireRoot() {
        if (!"ROOT".equals(CurrentUserHolder.getRole())) {
            throw new BusinessException(403, "只有 ROOT 可以修改记忆配置");
        }
    }

    /** 参数范围校验：越界直接拒绝，避免 0/负数造成容量与超时异常 */
    private void validate(MemorySettingsUpdateRequest request) {
        checkRange(request.getShortTermRounds(), 1, 100, "短期记忆轮数");
        checkRange(request.getShortTermTtlMinutes(), 1, 10080, "短期记忆过期时间（分钟）");
        checkRange(request.getLongTermExpireDays(), 1, 3650, "长期记忆过期天数");
        checkRange(request.getContextShortTermLimit(), 1, 50, "短期记忆注入条数");
        checkRange(request.getContextLongTermLimit(), 1, 50, "长期偏好注入条数");
        checkRange(request.getContextKeyFactLimit(), 1, 50, "关键信息注入条数");
        checkRange(request.getContextMaxChars(), 200, 20000, "注入上下文长度");
        checkRange(request.getRetrievalThreshold(), 0, 100, "检索阈值");
        checkRange(request.getMaxCachedSessions(), 10, 2000, "内存缓存会话数");
    }

    private void checkRange(Integer value, int min, int max, String name) {
        if (value == null) {
            return;
        }
        if (value < min || value > max) {
            throw new BusinessException(name + "必须在 " + min + "~" + max + " 之间");
        }
    }

    /** 新行初始化：全部字段先落成 yml 默认值，避免部分列为 NULL */
    private void applyDefaults(MemoryConfigEntity entity, MemoryProperties p) {
        entity.setEnabled(p.isEnabled() ? 1 : 0);
        entity.setShortTermRounds(p.getShortTermRounds());
        entity.setShortTermTtlMinutes(p.getShortTermTtlMinutes());
        entity.setLongTermExpireDays(p.getLongTermExpireDays());
        entity.setContextShortTermLimit(p.getContextShortTermLimit());
        entity.setContextLongTermLimit(p.getContextLongTermLimit());
        entity.setContextKeyFactLimit(p.getContextKeyFactLimit());
        entity.setContextMaxChars(p.getContextMaxChars());
        entity.setRetrievalThreshold(p.getRetrievalThreshold());
        entity.setMaxCachedSessions(p.getMaxCachedSessions());
    }

    /** 只覆盖请求里出现的字段 */
    private void applyChanges(MemoryConfigEntity entity, MemorySettingsUpdateRequest request) {
        if (request.getEnabled() != null) {
            entity.setEnabled(request.getEnabled() ? 1 : 0);
        }
        if (request.getShortTermRounds() != null) {
            entity.setShortTermRounds(request.getShortTermRounds());
        }
        if (request.getShortTermTtlMinutes() != null) {
            entity.setShortTermTtlMinutes(request.getShortTermTtlMinutes());
        }
        if (request.getLongTermExpireDays() != null) {
            entity.setLongTermExpireDays(request.getLongTermExpireDays());
        }
        if (request.getContextShortTermLimit() != null) {
            entity.setContextShortTermLimit(request.getContextShortTermLimit());
        }
        if (request.getContextLongTermLimit() != null) {
            entity.setContextLongTermLimit(request.getContextLongTermLimit());
        }
        if (request.getContextKeyFactLimit() != null) {
            entity.setContextKeyFactLimit(request.getContextKeyFactLimit());
        }
        if (request.getContextMaxChars() != null) {
            entity.setContextMaxChars(request.getContextMaxChars());
        }
        if (request.getRetrievalThreshold() != null) {
            entity.setRetrievalThreshold(request.getRetrievalThreshold());
        }
        if (request.getMaxCachedSessions() != null) {
            entity.setMaxCachedSessions(request.getMaxCachedSessions());
        }
    }
}
