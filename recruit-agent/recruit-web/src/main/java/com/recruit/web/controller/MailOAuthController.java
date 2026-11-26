package com.recruit.web.controller;

import com.recruit.app.service.MailOAuthService;
import com.recruit.common.api.R;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 邮箱 OAuth2 授权入口与回调。
 */
@Slf4j
@RestController
@RequestMapping("/recruit/mail/oauth")
@RequiredArgsConstructor
public class MailOAuthController {

    private final MailOAuthService mailOAuthService;

    @GetMapping("/authorize-url")
    @PreAuthorize("hasAuthority('recruit:mail:authorize')")
    public R<Map<String, String>> authorizeUrl() {
        return R.ok(Map.of("url", mailOAuthService.authorizeUrl()));
    }

    /**
     * OAuth2 回调由浏览器直接跳转，无 JWT；用 state 防重放。
     */
    @GetMapping(value = "/callback", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> callback(@RequestParam(required = false) String code,
                                           @RequestParam(required = false) String state,
                                           @RequestParam(required = false) String error) {
        if (error != null) {
            return html(false, "授权失败：" + error);
        }
        try {
            MailOAuthService.CallbackResult result = mailOAuthService.callback(code, state);
            return html(true, "邮箱 " + result.email() + " 授权成功，可关闭本页返回系统");
        } catch (Exception e) {
            log.warn("OAuth2 回调失败: {}", e.getMessage());
            return html(false, e.getMessage());
        }
    }

    private ResponseEntity<String> html(boolean success, String message) {
        String color = success ? "#16a34a" : "#dc2626";
        String body = "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">"
                + "<title>邮箱授权</title></head><body style=\"font-family:sans-serif;padding:48px;text-align:center\">"
                + "<h2 style=\"color:" + color + "\">" + (success ? "授权成功" : "授权失败") + "</h2>"
                + "<p>" + message + "</p></body></html>";
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(body);
    }
}
