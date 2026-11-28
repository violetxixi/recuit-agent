package com.recruit.auth.dto;

/**
 * 登出请求（可选 accessToken + 必填 refreshToken）。
 * accessToken 传了则一并拉黑（立即失效）；不传则只让 refresh 失效，access 自然过期。
 */
public class LogoutRequest {

    /** 必填，用于作废 refresh */
    private String refreshToken;

    /** 可选，立即让 access 失效 */
    private String accessToken;

    public String getRefreshToken() { return refreshToken; }
    public void setRefreshToken(String refreshToken) { this.refreshToken = refreshToken; }
    public String getAccessToken() { return accessToken; }
    public void setAccessToken(String accessToken) { this.accessToken = accessToken; }
}
