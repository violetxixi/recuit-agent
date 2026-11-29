package com.recruit.tool.support;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.recruit.tool.entity.AgentTool;
import com.recruit.tool.mapper.AgentToolMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 基于 {@code agent_tool.enabled} 的工具开关实现。
 * <p>
 * 取值规则：
 * <ul>
 *   <li>表中存在该工具且 enabled=0 → 停用；enabled=1 或 null → 启用；</li>
 *   <li>表中没有该工具（新增工具尚未播种）→ 默认启用，避免因漏配导致工具不可用；</li>
 *   <li>读取数据库失败 → 本次按启用处理并记录告警，避免数据库抖动把全部工具锁死；
 *       真正的开关判断仍然只有这一处，不存在代码硬编码旁路。</li>
 * </ul>
 * 性能：结果缓存 30 秒；管理后台修改工具状态时通过 {@link #invalidate()} 立即失效，
 * 保证"改完即生效"，同时避免每次工具调用都查库。
 */
@Component
public class DbToolSwitch implements ToolSwitch {

    private static final Logger log = LoggerFactory.getLogger(DbToolSwitch.class);

    /** 缓存有效期：仅作为兜底，正常路径由 invalidate() 立即刷新 */
    private static final long CACHE_TTL_MS = 30_000L;

    private final AgentToolMapper toolMapper;

    private volatile Map<String, Boolean> cache = new HashMap<>();
    private volatile long loadedAt = 0L;

    public DbToolSwitch(AgentToolMapper toolMapper) {
        this.toolMapper = toolMapper;
    }

    @Override
    public boolean isEnabled(String toolCode) {
        if (toolCode == null || toolCode.isBlank()) {
            return true;
        }
        refreshIfExpired();
        Boolean enabled = cache.get(toolCode);
        return enabled == null || enabled;
    }

    /** 工具目录变更后调用，立即让新状态生效（下一次工具调用就会重新读库） */
    public void invalidate() {
        loadedAt = 0L;
    }

    private void refreshIfExpired() {
        if (loadedAt > 0L && System.currentTimeMillis() - loadedAt < CACHE_TTL_MS) {
            return;
        }
        synchronized (this) {
            if (loadedAt > 0L && System.currentTimeMillis() - loadedAt < CACHE_TTL_MS) {
                return;
            }
            try {
                List<AgentTool> tools = toolMapper.selectList(new QueryWrapper<>());
                Map<String, Boolean> snapshot = new HashMap<>();
                for (AgentTool tool : tools) {
                    if (tool.getToolCode() == null) {
                        continue;
                    }
                    snapshot.put(tool.getToolCode(), tool.getEnabled() == null || tool.getEnabled() == 1);
                }
                cache = snapshot;
            } catch (RuntimeException e) {
                log.warn("读取 agent_tool.enabled 失败，本次调用按启用处理: {}", e.getMessage());
            }
            loadedAt = System.currentTimeMillis();
        }
    }
}
