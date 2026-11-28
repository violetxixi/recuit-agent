package com.recruit.auth;

import java.io.Serializable;

/**
 * 当前登录用户快照，从 JWT claims 解析出来，注入 SecurityContext 与 ThreadLocal。
 * <p>
 * 仅在 Spring Security Filter 链里生效；不要跨请求缓存（ThreadLocal 会被移除）。
 */
public class CurrentUser implements Serializable {

    private static final long serialVersionUID = 1L;

    private final Long userId;
    private final String username;
    private final String role;

    public CurrentUser(Long userId, String username, String role) {
        this.userId = userId;
        this.username = username;
        this.role = role;
    }

    public Long getUserId() { return userId; }
    public String getUsername() { return username; }
    public String getRole() { return role; }

    @Override
    public String toString() {
        return "CurrentUser{userId=" + userId + ", username='" + username + "', role='" + role + "'}";
    }
}
