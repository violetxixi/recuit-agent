package com.recruit.resume.dto;

import java.util.List;

/**
 * 执行匹配的请求体。
 * <p>
 * jdId 必填；resumeIds 为空表示对当前用户全部"解析成功"的简历批量匹配，
 * 非空则只匹配指定简历（后端会逐个校验归属，越权返回 403）。
 */
public class MatchRunRequest {

    /** 目标岗位 JD id */
    private Long jdId;

    /** 指定简历 id 列表；为空 = 全部已解析成功的简历 */
    private List<Long> resumeIds;

    public Long getJdId() { return jdId; }
    public void setJdId(Long jdId) { this.jdId = jdId; }

    public List<Long> getResumeIds() { return resumeIds; }
    public void setResumeIds(List<Long> resumeIds) { this.resumeIds = resumeIds; }
}
