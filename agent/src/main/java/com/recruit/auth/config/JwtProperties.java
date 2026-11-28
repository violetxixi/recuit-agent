package com.recruit.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * JWT 双 token 认证配置属性，对应 application.yml 中 jwt.* 前缀。
 * <p>
 * 全部为系统内部参数（密钥、ttl 等），不暴露前端、不允许用户在表单中填写。
 * 生产环境应通过环境变量覆盖 jwt.secret（至少 32 字节，HS256 要求）。
 */
@ConfigurationProperties(prefix = "jwt")
public class JwtProperties {

    /** HS256 签名密钥（至少 32 字节） */
    private String secret = "recruit-agent-jwt-secret-key-must-be-at-least-32-bytes-long-2026";

    /** Access Token 有效期（秒），默认 30 分钟 */
    private long accessTtl = 1800;

    /** Refresh Token 有效期（秒），默认 7 天 */
    private long refreshTtl = 604800;

    /** Refresh Token 是否轮换：每次用 refresh 刷新 access 时是否签发新的 refresh */
    private boolean refreshRotate = true;

    /** 启动时播种 root 用户的默认密码 */
    private String rootPassword = "admin123";

    public String getSecret() { return secret; }
    public void setSecret(String secret) { this.secret = secret; }
    public long getAccessTtl() { return accessTtl; }
    public void setAccessTtl(long accessTtl) { this.accessTtl = accessTtl; }
    public long getRefreshTtl() { return refreshTtl; }
    public void setRefreshTtl(long refreshTtl) { this.refreshTtl = refreshTtl; }
    public boolean isRefreshRotate() { return refreshRotate; }
    public void setRefreshRotate(boolean refreshRotate) { this.refreshRotate = refreshRotate; }
    public String getRootPassword() { return rootPassword; }
    public void setRootPassword(String rootPassword) { this.rootPassword = rootPassword; }
}
