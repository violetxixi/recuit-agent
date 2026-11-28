package com.recruit.auth.controller;

import com.recruit.auth.dto.*;
import com.recruit.common.Result;
import com.recruit.user.service.UserService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

/**
 * 认证接口。
 * 路径前缀（含 context-path）：/recruit/auth
 * <p>
 * 全部匿名放行（SecurityConfig 已配置 requestMatchers("/auth/**").permitAll()）。
 */
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final UserService userService;

    public AuthController(UserService userService) {
        this.userService = userService;
    }

    /** 注册普通用户；username="root" 保留 */
    @PostMapping("/register")
    public Result<RegisterResponse> register(@Valid @RequestBody RegisterRequest req) {
        return Result.success(userService.register(req));
    }

    /** 账号密码登录，返回双 token + 当前用户信息（脱敏） */
    @PostMapping("/login")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest req) {
        return Result.success(userService.login(req));
    }

    /** 用 refresh token 换 access token（可选轮换 refresh）；返回双 token + user */
    @PostMapping("/refresh")
    public Result<RefreshResponse> refresh(@Valid @RequestBody RefreshRequest req) {
        return Result.success(userService.refresh(req));
    }

    /** 当前登录用户（从 JWT 解析，走 CurrentUserHolder） */
    @GetMapping("/me")
    public Result<UserInfo> me() {
        return Result.success(userService.me());
    }

    /** 登出：refresh 立即失效，access 自动过期（可一并拉黑） */
    @PostMapping("/logout")
    public Result<Void> logout(@RequestBody(required = false) LogoutRequest req) {
        if (req != null && (req.getRefreshToken() != null && !req.getRefreshToken().isBlank()
                || req.getAccessToken() != null && !req.getAccessToken().isBlank())) {
            userService.logout(req);
        }
        return Result.success();
    }
}
