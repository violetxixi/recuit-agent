package com.recruit.personaltool.dto;

import java.util.Map;

/**
 * 个人工具测试调用入参：参数由前端按参数定义填写后以 JSON 对象提交。
 */
public class PersonalToolTestRequest {

    private Map<String, Object> args;

    public Map<String, Object> getArgs() { return args; }
    public void setArgs(Map<String, Object> args) { this.args = args; }
}
