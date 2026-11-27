package com.recruit.infra.security;

import com.recruit.common.security.LoginUser;
import com.recruit.domain.entity.User;
import com.recruit.infra.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录用户与权限快照加载（本地缓存，角色变更时调用 evict）。
 */
@Service
@RequiredArgsConstructor
public class UserAuthService {

    private final UserMapper userMapper;
    private final Map<Long, LoginUser> cache = new ConcurrentHashMap<>();

    public LoginUser load(Long userId) {
        return cache.computeIfAbsent(userId, id -> {
            User user = userMapper.selectById(id);
            if (user == null) {
                return null;
            }
            Set<String> roles = userMapper.selectRoleCodes(id);
            Set<String> perms = userMapper.selectPermCodes(id);
            String dataScope = resolveDataScope(userMapper.selectDataScopes(id));
            return new LoginUser(id, user.getUsername(), user.getNickname(), user.getDeptId(),
                    dataScope, roles, perms);
        });
    }

    /**
     * 多角色取最宽数据范围：ALL > DEPT_AND_CHILD > DEPT > SELF。
     */
    private String resolveDataScope(Set<String> scopes) {
        if (scopes == null || scopes.isEmpty()) {
            return "SELF";
        }
        if (scopes.contains("ALL")) {
            return "ALL";
        }
        if (scopes.contains("DEPT_AND_CHILD")) {
            return "DEPT_AND_CHILD";
        }
        if (scopes.contains("DEPT")) {
            return "DEPT";
        }
        return "SELF";
    }

    public void evict(Long userId) {
        cache.remove(userId);
    }
}
