package com.recruit.domain.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;
import java.util.Set;

/**
 * 认证相关 DTO。
 */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record LoginRequest(@NotBlank(message = "用户名不能为空") String username,
                               @NotBlank(message = "密码不能为空") String password) {
    }

    public record RefreshRequest(@NotBlank String refreshToken) {
    }

    public record PasswordRequest(@NotBlank String oldPassword,
                                  @NotBlank String newPassword) {
    }

    public record TokenResponse(String accessToken, String refreshToken, long expiresIn, UserInfoVO user) {
    }

    public record UserInfoVO(Long id, String username, String nickname, Long deptId,
                             Set<String> roles, Set<String> permissions, List<MenuVO> menus) {
    }

    public record MenuVO(Integer menuId, String name, String path, String icon) {
    }
}
