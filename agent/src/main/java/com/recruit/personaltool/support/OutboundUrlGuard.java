package com.recruit.personaltool.support;

import com.recruit.common.BusinessException;
import com.recruit.personaltool.config.PersonalToolProperties;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * 出站 URL 安全校验。
 * <p>
 * 个人工具允许用户配置任意 HTTP 地址，必须防住 SSRF：
 * <ul>
 *   <li>只允许 http/https；</li>
 *   <li>默认禁止回环、内网、链路本地地址（localhost / 127.x / 10.x / 192.168.x / 172.16-31.x / 169.254.x / ::1）；</li>
 *   <li>本地调试需要访问内网 MCP 时，可显式打开 {@code personal-tool.allow-private-network}。</li>
 * </ul>
 * 调用方还需禁止自动重定向（避免 302 绕过校验跳转到内网）。
 */
@Component
public class OutboundUrlGuard {

    private final PersonalToolProperties properties;

    public OutboundUrlGuard(PersonalToolProperties properties) {
        this.properties = properties;
    }

    /** 校验出站地址；不合法直接抛业务异常（可读提示返回给前端/模型） */
    public void validate(String url) {
        URI uri = parse(url);
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new BusinessException("接口地址仅支持 http/https：" + url);
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new BusinessException("接口地址缺少主机名：" + url);
        }
        if (uri.getUserInfo() != null) {
            throw new BusinessException("接口地址不允许携带用户名密码，请使用鉴权配置");
        }
        if (!properties.isAllowPrivateNetwork() && isPrivateHost(host)) {
            throw new BusinessException("出于安全考虑，禁止访问内网/回环地址：" + host
                    + "（本地调试可打开 personal-tool.allow-private-network）");
        }
    }

    private URI parse(String url) {
        if (url == null || url.isBlank()) {
            throw new BusinessException("接口地址不能为空");
        }
        try {
            return new URI(url.trim());
        } catch (URISyntaxException e) {
            throw new BusinessException("接口地址格式非法：" + url);
        }
    }

    /** 判断是否内网/回环/链路本地地址（仅做字面量判断，不做 DNS 解析，避免阻塞） */
    static boolean isPrivateHost(String host) {
        String h = host.toLowerCase(Locale.ROOT);
        if ("localhost".equals(h) || h.endsWith(".localhost")) {
            return true;
        }
        if ("::1".equals(h) || "0:0:0:0:0:0:0:1".equals(h) || "[::1]".equals(h)) {
            return true;
        }
        if (h.startsWith("fc") || h.startsWith("fd") || h.startsWith("fe80")) {
            // IPv6 唯一本地地址 fc00::/7 与链路本地 fe80::/10
            return true;
        }
        String[] parts = h.split("\\.");
        if (parts.length != 4) {
            return false;
        }
        try {
            int a = Integer.parseInt(parts[0]);
            int b = Integer.parseInt(parts[1]);
            if (a == 127 || a == 10 || a == 0) {
                return true;
            }
            if (a == 192 && b == 168) {
                return true;
            }
            if (a == 172 && b >= 16 && b <= 31) {
                return true;
            }
            return a == 169 && b == 254;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
