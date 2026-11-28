package com.recruit.auth.dto;

/** 登录响应体：双 token + 用户信息（不含密码） */
public class LoginResponse {

    private String accessToken;
    private String refreshToken;
    private long expiresIn;  // access token 剩余有效期（秒）
    private UserInfo user;   // 当前登录用户信息（脱敏）

    public LoginResponse() {}

    public LoginResponse(String accessToken, String refreshToken, long expiresIn, UserInfo user) {
        this.accessToken = accessToken;
        this.refreshToken = refreshToken;
        this.expiresIn = expiresIn;
        this.user = user;
    }

    public String getAccessToken() { return accessToken; }
    public void setAccessToken(String accessToken) { this.accessToken = accessToken; }
    public String getRefreshToken() { return refreshToken; }
    public void setRefreshToken(String refreshToken) { this.refreshToken = refreshToken; }
    public long getExpiresIn() { return expiresIn; }
    public void setExpiresIn(long expiresIn) { this.expiresIn = expiresIn; }
    public UserInfo getUser() { return user; }
    public void setUser(UserInfo user) { this.user = user; }
}
