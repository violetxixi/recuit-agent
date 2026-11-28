package com.recruit.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.common.Result;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * JWT Access Token 认证过滤器。
 * <p>
 * 从 {@code Authorization: Bearer <token>} 取出 access token，校验签名/过期/黑名单，
 * 校验通过则把 {@link CurrentUser} 封装成 {@link UsernamePasswordAuthenticationToken}
 * 注入 SecurityContext。刷新 token 不在此校验（只在 {@link UserServiceImpl#refresh} 里做）。
 * <p>
 * 错误返回 HTTP 401 + body（JSON Result），不抛异常——Filter 在 DispatcherServlet 之前，
 * 抛异常 GlobalExceptionHandler 接不到，会变成 500。
 */
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthFilter.class);

    private final JwtUtil jwtUtil;
    private final ObjectMapper objectMapper;

    public JwtAuthFilter(JwtUtil jwtUtil, ObjectMapper objectMapper) {
        this.jwtUtil = jwtUtil;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = authHeader.substring(7).trim();
        if (token.isEmpty()) {
            writeUnauthorized(response, "无效的认证凭证");
            return;
        }

        // 先判"签名合法但过期"还是"签名非法/篡改"
        boolean expired = jwtUtil.isExpired(token);
        if (expired) {
            writeUnauthorized(response, "登录已过期，请重新登录");
            return;
        }

        Claims claims = jwtUtil.parse(token);
        if (claims == null) {
            writeUnauthorized(response, "无效的认证凭证");
            return;
        }

        // 只接受 access token 类型
        String type = claims.get(JwtUtil.CLAIM_TYPE, String.class);
        if (!JwtUtil.TYPE_ACCESS.equals(type)) {
            writeUnauthorized(response, "token 类型非法");
            return;
        }

        Long userId = claims.get(JwtUtil.CLAIM_USER_ID, Long.class);
        String username = claims.get(JwtUtil.CLAIM_USERNAME, String.class);
        String role = claims.get(JwtUtil.CLAIM_ROLE, String.class);

        CurrentUser user = new CurrentUser(userId, username, role);
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + role));
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(user, null, authorities);

        SecurityContextHolder.getContext().setAuthentication(auth);
        try {
            filterChain.doFilter(request, response);
        } finally {
            // 必清，防 ThreadLocal 泄漏（虽然 SecurityContextHolder 内部是 ThreadLocal）
            SecurityContextHolder.clearContext();
        }
    }

    private void writeUnauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(Result.error(401, message)));
    }
}
