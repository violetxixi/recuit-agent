package com.recruit.llm.enums;

/**
 * 模型可见范围：决定"谁能看到 / 使用 / 管理这个模型"。
 * <p>
 * 系统不再内置任何预设模型，模型只有两类来源：
 * <ul>
 *   <li>{@link #PLATFORM}：系统全局共享模型，仅 ROOT 可录入/编辑/删除，所有登录用户可见且可直接调用；</li>
 *   <li>{@link #PRIVATE}：用户私有模型，仅创建者本人可见、可编辑、可使用，任何其他用户（包括 ROOT）都无法访问。</li>
 * </ul>
 */
public final class ModelScope {

    /** 系统全局共享模型（仅 ROOT 可管理，全部登录用户可见可用） */
    public static final String PLATFORM = "PLATFORM";

    /** 仅创建者本人可见可用（普通用户自建模型固定为该类型） */
    public static final String PRIVATE = "PRIVATE";

    private ModelScope() {}
}
