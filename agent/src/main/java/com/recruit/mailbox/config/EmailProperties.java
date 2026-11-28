package com.recruit.mailbox.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 邮箱绑定配置属性，对应 application.yml 中 email.* 前缀。
 * <p>
 * 这些参数只控制"验证码"的行为，不涉及系统级密钥：
 * <ul>
 *   <li>codeTtlSeconds：验证码有效期（秒），写入 Redis 时作为 TTL；</li>
 *   <li>resendIntervalSeconds：同一用户两次发送验证码的最小间隔（秒），防刷；</li>
 *   <li>fromName / fromAddress：验证邮件的发件人显示名与地址，fromAddress 为空时回退 spring.mail.username。</li>
 * </ul>
 */
@ConfigurationProperties(prefix = "email")
public class EmailProperties {

    /** 验证码有效期（秒），默认 5 分钟 */
    private long codeTtlSeconds = 300;

    /** 重发间隔（秒），默认 60 秒 */
    private long resendIntervalSeconds = 60;

    /** 发件人显示名 */
    private String fromName = "招聘智能体";

    /** 发件人地址；为空时回退使用 spring.mail.username */
    private String fromAddress = "";

    public long getCodeTtlSeconds() { return codeTtlSeconds; }
    public void setCodeTtlSeconds(long codeTtlSeconds) { this.codeTtlSeconds = codeTtlSeconds; }

    public long getResendIntervalSeconds() { return resendIntervalSeconds; }
    public void setResendIntervalSeconds(long resendIntervalSeconds) { this.resendIntervalSeconds = resendIntervalSeconds; }

    public String getFromName() { return fromName; }
    public void setFromName(String fromName) { this.fromName = fromName; }

    public String getFromAddress() { return fromAddress; }
    public void setFromAddress(String fromAddress) { this.fromAddress = fromAddress; }
}
