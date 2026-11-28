package com.recruit.auth.dto;

import jakarta.validation.constraints.NotBlank;

/** Refresh Token 刷新请求 */
public class RefreshRequest {

    @NotBlank(message = "refreshToken 不能为空")
    private String refreshToken;

    public String getRefreshToken() { return refreshToken; }
    public void setRefreshToken(String refreshToken) { this.refreshToken = refreshToken; }
}
