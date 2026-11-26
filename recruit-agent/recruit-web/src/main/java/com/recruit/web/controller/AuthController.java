package com.recruit.web.controller;

import com.recruit.app.service.AuthService;
import com.recruit.common.api.R;
import com.recruit.common.security.LoginUser;
import com.recruit.common.security.SecurityUtils;
import com.recruit.domain.dto.AuthDtos;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证接口。
 */
@RestController
@RequestMapping("/recruit/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public R<AuthDtos.TokenResponse> login(@Valid @RequestBody AuthDtos.LoginRequest request,
                                           HttpServletRequest servletRequest) {
        return R.ok(authService.login(request, clientIp(servletRequest)));
    }

    @PostMapping("/refresh")
    public R<AuthDtos.TokenResponse> refresh(@Valid @RequestBody AuthDtos.RefreshRequest request) {
        return R.ok(authService.refresh(request.refreshToken()));
    }

    @GetMapping("/me")
    public R<AuthDtos.UserInfoVO> me() {
        LoginUser user = SecurityUtils.requireUser();
        return R.ok(authService.userInfo(user.getUserId()));
    }

    @PostMapping("/password")
    public R<Void> changePassword(@Valid @RequestBody AuthDtos.PasswordRequest request) {
        authService.changePassword(SecurityUtils.requireUser().getUserId(), request);
        return R.ok();
    }

    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
