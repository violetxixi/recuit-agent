package com.recruit.common.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web 通用配置：跨域 + 通用拦截器。
 * <p>
 * 跨域策略：dev 模式（spring.profiles.active 未设置或为 dev）放开所有来源，方便 Vite / Webpack
 * 开发服务器直接联调（Vite proxy 也能同源，但放开后 curl/Postman/直连都能用）。
 * prod 模式下应收紧 origins 到具体域名（部署时通过 spring.profiles.active=prod +
 * 生产 profile 覆盖此配置）。
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOriginPatterns("*")         // allowedOriginPatterns 支持通配，allowedOrigins 不支持
                .allowedMethods("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS")
                .allowedHeaders("*")                  // 允许所有请求头（包括 Authorization）
                .allowCredentials(false)              // JWT 无状态，不发 Cookie；若开启 Cookie 需配合 allowedOrigins
                .maxAge(3600);
    }
}
