package com.recruit.auth.dto;

/**
 * 登录/刷新/me 接口返回的用户信息（脱敏：不含密码）。
 * 对齐前端 CurrentUser 类型（id / username / role）。
 */
public class UserInfo {

    private Long id;
    private String username;
    private String role;

    public UserInfo() {}

    public UserInfo(Long id, String username, String role) {
        this.id = id;
        this.username = username;
        this.role = role;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
}
