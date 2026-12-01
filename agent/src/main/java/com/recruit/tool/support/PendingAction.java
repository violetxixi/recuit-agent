package com.recruit.tool.support;

import org.springframework.security.core.context.SecurityContext;

import java.util.function.Supplier;

/**
 * 待确认的写操作（P2 确认令牌）。
 * <p>
 * 只保存在内存中：可覆盖"对话内 + 页面刷新"的确认场景，后端重启后失效。
 * 之所以不在数据库存参数，是因为动作本身是已绑定业务 Service 的闭包，无法安全序列化；
 * 如后续需要跨实例/跨重启恢复，应改为"工具编码 + 参数 JSON + 统一分发器"。
 *
 * @param id              待确认动作 id（下发给前端）
 * @param userId          发起用户，确认时必须一致
 * @param sessionId       所属会话，用于页面刷新后按会话恢复卡片
 * @param toolCode        工具编码
 * @param actionKey       动作参数签名：同一工具的不同参数必须生成不同卡片，避免"标记第 1 封已读"被复用到第 2 封
 * @param title           动作标题（用户可读，如"重新解析简历"）
 * @param target          操作目标（用户可读，如"简历 ID：1"）
 * @param message         给用户看的确认说明
 * @param expireAt        过期时间（epoch millis）
 * @param securityContext 发起时的登录上下文，确认执行时恢复
 * @param queryText       发起时的用户输入，用于评测日志
 * @param executor        确认后真正执行的动作，返回统一 JSON
 */
public record PendingAction(String id,
                            Long userId,
                            Long sessionId,
                            String toolCode,
                            String actionKey,
                            String title,
                            String target,
                            String message,
                            long expireAt,
                            SecurityContext securityContext,
                            String queryText,
                            Supplier<String> executor) {
}
