package com.recruit.auth.dto;

/** 刷新响应：返回新 access；如果 rotate=true 也会带新 refresh；同时带用户信息 */
public class RefreshResponse {

    private String accessToken;
    /** 可能为 null（rotate=false 时不发新 refresh） */
    private String refreshToken;
    private long expiresIn;
    private UserInfo user;  // 当前登录用户信息（脱敏）

    public RefreshResponse() {}

    public RefreshResponse(String accessToken, String refreshToken, long expiresIn, UserInfo user) {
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
