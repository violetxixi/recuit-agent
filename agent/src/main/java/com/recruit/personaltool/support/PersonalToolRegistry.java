package com.recruit.personaltool.support;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.recruit.personaltool.config.PersonalToolProperties;
import com.recruit.personaltool.entity.PersonalTool;
import com.recruit.personaltool.mapper.PersonalToolMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 个人工具注册表（按用户隔离 + 短 TTL 缓存）。
 * <p>
 * 每轮对话都会查询"当前用户启用了哪些个人工具"，如果每次都查库会给对话增加固定开销；
 * 这里做 10 秒（可配置）的按用户缓存，工具新增/编辑/启停后主动失效。
 * 缓存只存"启用的工具"，停用工具永远不会被下发或执行。
 */
@Component
public class PersonalToolRegistry {

    private final PersonalToolMapper mapper;
    private final PersonalToolProperties properties;
    private final Map<Long, CacheEntry> cache = new ConcurrentHashMap<>();

    private record CacheEntry(List<PersonalTool> tools, long expireAt) {
    }

    public PersonalToolRegistry(PersonalToolMapper mapper, PersonalToolProperties properties) {
        this.mapper = mapper;
        this.properties = properties;
    }

    /** 当前用户全部启用的个人工具（按 id 升序，保证下发顺序稳定） */
    public List<PersonalTool> listEnabled(Long userId) {
        if (userId == null) {
            return Collections.emptyList();
        }
        long now = System.currentTimeMillis();
        CacheEntry cached = cache.get(userId);
        if (cached != null && cached.expireAt() > now) {
            return cached.tools();
        }
        QueryWrapper<PersonalTool> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId)
                .eq("enabled", 1)
                .orderByAsc("id");
        List<PersonalTool> tools = mapper.selectList(wrapper);
        List<PersonalTool> result = tools == null
                ? Collections.<PersonalTool>emptyList() : new ArrayList<>(tools);
        cache.put(userId, new CacheEntry(result, now + properties.getCacheTtlMs()));
        return result;
    }

    /** 按编码查找当前用户启用的工具；没有返回 null */
    public PersonalTool findEnabled(Long userId, String toolCode) {
        if (userId == null || toolCode == null) {
            return null;
        }
        for (PersonalTool tool : listEnabled(userId)) {
            if (toolCode.equals(tool.getToolCode())) {
                return tool;
            }
        }
        return null;
    }

    /** 工具变更后必须调用：新增/编辑/启停/删除/测试写操作后 */
    public void invalidate(Long userId) {
        if (userId != null) {
            cache.remove(userId);
        }
    }

    /** 全量失效：MCP 服务器变更可能影响多个工具时使用 */
    public void invalidateAll() {
        cache.clear();
    }
}
