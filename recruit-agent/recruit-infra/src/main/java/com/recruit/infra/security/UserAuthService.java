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
            return new LoginUser(id, user.getUsername(), user.getNickname(), user.getDeptId(), roles, perms);
        });
    }

    public void evict(Long userId) {
        cache.remove(userId);
    }
}
