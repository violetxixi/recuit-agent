package com.recruit.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 健康检查接口。
 * <p>
 * 访问路径：{@code GET /recruit/health}（context-path 已配置为 /recruit）。
 * 按需求固定返回 {@code {"status":"ok"}}，不包裹统一返回体 Result。
 */
@RestController
public class HealthController {

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }
}
