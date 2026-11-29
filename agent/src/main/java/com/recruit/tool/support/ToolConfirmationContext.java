package com.recruit.tool.support;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 确认执行标记：确认接口重放动作时，告诉执行器"本次已获用户确认，不要再生成待确认卡片"。
 * <p>
 * 用 ThreadLocal 而不是参数透传，避免修改所有工具方法的签名；确认执行在当前线程完成。
 */
public final class ToolConfirmationContext {

    private static final ThreadLocal<Set<String>> APPROVED = ThreadLocal.withInitial(HashSet::new);

    private ToolConfirmationContext() {
    }

    /** 当前工具是否处于"已确认"执行状态 */
    public static boolean isApproved(String toolCode) {
        return toolCode != null && APPROVED.get().contains(toolCode);
    }

    /** 在已确认状态下执行动作，执行完恢复，避免线程复用误放行 */
    public static String runApproved(String toolCode, Supplier<String> action) {
        Set<String> approved = APPROVED.get();
        approved.add(toolCode);
        try {
            return action.get();
        } finally {
            approved.remove(toolCode);
            if (approved.isEmpty()) {
                APPROVED.remove();
            }
        }
    }
}
