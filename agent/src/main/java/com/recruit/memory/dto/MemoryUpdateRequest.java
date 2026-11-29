package com.recruit.memory.dto;

/**
 * 记忆编辑请求（三个字段均为可选，只更新传入的字段）。
 * <p>
 * 对应接口：PUT /recruit/memories/{id}
 */
public class MemoryUpdateRequest {

    /** 修正后的记忆内容；为空表示不修改 */
    private String content;

    /** 重要度 1-5；为空表示不修改 */
    private Integer importance;

    /** 是否永久保留：1 永久，0 临时；为空表示不修改 */
    private Integer permanent;

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public Integer getImportance() { return importance; }
    public void setImportance(Integer importance) { this.importance = importance; }

    public Integer getPermanent() { return permanent; }
    public void setPermanent(Integer permanent) { this.permanent = permanent; }
}
