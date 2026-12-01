package com.recruit.auth.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.auth.JwtAuthFilter;
import com.recruit.auth.JwtUtil;
import com.recruit.common.Result;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.io.IOException;

/**
 * Spring Security 鉴权链配置。
 * <p>
 * 无状态 JWT 架构：
 * <ul>
 *   <li>SessionCreationPolicy.STATELESS —— 不建 JSESSIONID，完全依赖 JWT</li>
 *   <li>csrf.disable() —— 无状态下 CSRF 无意义</li>
 *   <li>匿名放行：{@code /auth/**}（注册/登录/刷新） + {@code /health}（健康检查）</li>
 *   <li>其余全部 authenticated（Service 层再做行级权限）</li>
 * </ul>
 * <p>
 * 认证/授权边界：
 * <ul>
 *   <li>**认证失败（401）**：JwtAuthFilter 拦截 —— token 无效/过期/类型错/黑名单 → Filter 直接写 401 JSON body</li>
 *   <li>**Spring Security Filter 层拒绝（401/403）**：没带 token 却访问了需要 authenticated 的接口 → AuthenticationEntryPoint 返回 401 JSON；角色不匹配 → AccessDeniedHandler 返回 403 JSON</li>
 *   <li>**授权失败（403）**：Service 层 checkVisibility/checkOwnership 抛 BusinessException(403) → GlobalExceptionHandler 返回 HTTP 200 + body.code=403</li>
 *   <li>**业务正常**：HTTP 200 + body.code=0</li>
 * </ul>
 * 三套边界语义清晰，前端按 HTTP 状态码 + body.code 双重判断即可。
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   JwtUtil jwtUtil,
                                                   ObjectMapper objectMapper) throws Exception {
        JwtAuthFilter jwtAuthFilter = new JwtAuthFilter(jwtUtil, objectMapper);

        http
            .csrf(csrf -> csrf.disable())
            // 跨域：CORS 预检请求（OPTIONS，不带 Authorization）必须放行，
            // 否则 SSE/普通接口在浏览器跨域直连时会被鉴权链拦成 401。
            // withDefaults() 会复用 WebMvcConfig 中注册的跨域规则。
            .cors(Customizer.withDefaults())
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(req -> req
                    // SSE 等异步请求完成后，容器会再次分发（ASYNC/ERROR dispatch），此时线程上没有 JWT 上下文。
                    // 若对全部 dispatcher 都做鉴权，会在响应已提交后抛 AccessDenied，打断 SseEmitter 的正常 complete，
                    // 前端读不到流结束（表现为发送按钮一直禁用、只能刷新页面）。只对原始 REQUEST 分发鉴权即可。
                    .shouldFilterAllDispatcherTypes(false)
                    .requestMatchers("/auth/**").permitAll()
                    .requestMatchers("/health").permitAll()
                    // 候选人邮件里的确认/拒绝链接：仅凭一次性 token 鉴权，必须匿名可访问
                    .requestMatchers("/interviews/confirm", "/interviews/reject").permitAll()
                    // 候选人 AI 面试房间：仅凭 token 鉴权，候选人无需登录
                    .requestMatchers("/interviews/public/ai/**").permitAll()
                    // 本地 MCP 服务：标准 MCP 客户端不带 JWT，匿名放行（可选 X-MCP-Token 在 Controller 内校验）
                    .requestMatchers("/mcp", "/mcp/**").permitAll()
                    .anyRequest().authenticated())
            // === 异常处理（和 JwtAuthFilter 风格统一：JSON body + 正确 HTTP 状态码）===
            .exceptionHandling(ex -> ex
                    // 认证失败：未登录 / token 无效 → 401（Spring Security Filter 层拒绝，JwtAuthFilter 自己拒绝的已经提前返回了）
                    .authenticationEntryPoint((request, response, authException) ->
                            writeJson(response, HttpServletResponse.SC_UNAUTHORIZED,
                                    Result.error(401, "未登录或 token 无效")))
                    // 授权失败：已登录但角色不足 → 403（本项目 Service 层做行级权限，Spring Security 层不会触发这个，
                    // 但配置上留个兜底，未来如果加 hasRole/hasAuthority 规则时能正确返回）
                    .accessDeniedHandler((request, response, accessDeniedException) ->
                            writeJson(response, HttpServletResponse.SC_FORBIDDEN,
                                    Result.error(403, "无访问权限"))))
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    private void writeJson(HttpServletResponse response, int status, Result<?> body) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(new ObjectMapper().writeValueAsString(body));
    }
}
