package com.recruit.common.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

/**
 * 安全上下文工具。
 */
public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static Optional<LoginUser> currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof LoginUser loginUser)) {
            return Optional.empty();
        }
        return Optional.of(loginUser);
    }

    public static LoginUser requireUser() {
        return currentUser().orElseThrow(() -> new IllegalStateException("未登录"));
    }

    public static Long userId() {
        return currentUser().map(LoginUser::getUserId).orElse(null);
    }

    public static String username() {
        return currentUser().map(LoginUser::getUsername).orElse("system");
    }

    public static boolean hasPermission(String perm) {
        return currentUser().map(u -> u.getPermissions().contains(perm)).orElse(false);
    }

    /**
     * 当前用户数据范围；无登录上下文（定时任务/系统线程）按 ALL 处理。
     */
    public static String dataScope() {
        return currentUser()
                .map(u -> u.getDataScope() == null ? "SELF" : u.getDataScope())
                .orElse("ALL");
    }

    public static Long deptId() {
        return currentUser().map(LoginUser::getDeptId).orElse(null);
    }
}
