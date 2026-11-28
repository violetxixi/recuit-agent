package com.recruit.auth;

/**
 * 当前登录用户工具类，从 {@link org.springframework.security.core.context.SecurityContextHolder} 取用户。
 * <p>
 * Controller / Service 中直接调用 {@code CurrentUserHolder.get()} 即可拿到 userId/username/role。
 * 内部实现依赖 JwtAuthFilter 注入的 Principal，未登录时返回 null。
 */
public final class CurrentUserHolder {

    private CurrentUserHolder() {}

    /** 获取当前登录用户，未登录返回 null */
    public static CurrentUser get() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return null;
        }
        Object principal = auth.getPrincipal();
        return principal instanceof CurrentUser cu ? cu : null;
    }

    /** 当前登录用户 userId，未登录返回 null */
    public static Long getUserId() {
        CurrentUser u = get();
        return u == null ? null : u.getUserId();
    }

    /** 当前登录用户 username，未登录返回 null */
    public static String getUsername() {
        CurrentUser u = get();
        return u == null ? null : u.getUsername();
    }

    /** 当前登录用户 role，未登录返回 null */
    public static String getRole() {
        CurrentUser u = get();
        return u == null ? null : u.getRole();
    }
}
