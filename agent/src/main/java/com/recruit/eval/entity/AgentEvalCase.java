package com.recruit.eval.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * Agent 路由黄金用例（P3）。
 * 只做"输入 → 期望工具/域"的静态登记，离线运行时由 AgentIntentRouter 判定。
 */
@TableName("agent_eval_case")
public class AgentEvalCase {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 用例编码，全局唯一 */
    private String caseCode;

    /** 期望业务域：MAIL/CLASSIFY/RESUME/RECRUIT_FLOW/TASK */
    private String domain;

    /** 用户输入 */
    private String inputText;

    /** 期望工具编码（与 @Tool(name) 一致） */
    private String expectedTool;

    /** 1=启用，0=停用 */
    private Integer enabled;

    private String remark;

    private LocalDateTime createTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getCaseCode() { return caseCode; }
    public void setCaseCode(String caseCode) { this.caseCode = caseCode; }

    public String getDomain() { return domain; }
    public void setDomain(String domain) { this.domain = domain; }

    public String getInputText() { return inputText; }
    public void setInputText(String inputText) { this.inputText = inputText; }

    public String getExpectedTool() { return expectedTool; }
    public void setExpectedTool(String expectedTool) { this.expectedTool = expectedTool; }

    public Integer getEnabled() { return enabled; }
    public void setEnabled(Integer enabled) { this.enabled = enabled; }

    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
}
