package com.recruit.personaltool.dto;

/**
 * 个人工具的参数定义。
 * <p>
 * 前端以 JSON 数组提交，后端持久化到 personal_tool.param_schema；
 * 调用时据此做参数类型校验、默认值填充，并转换为下发给模型 JSON Schema。
 * <p>
 * 支持的 type：string / integer / number / boolean / object / array。
 */
public class ParamDefinition {

    /** 参数名（同时作为模板变量 {{args.name}}） */
    private String name;

    /** 参数类型：string / integer / number / boolean / object / array */
    private String type = "string";

    /** 是否必填 */
    private Boolean required = false;

    /** 参数说明：会写进工具定义，帮助模型正确填写 */
    private String description;

    /** 默认值：非必填参数未传时使用 */
    private Object defaultValue;

    public ParamDefinition() {
    }

    public ParamDefinition(String name, String type, Boolean required, String description, Object defaultValue) {
        this.name = name;
        this.type = type;
        this.required = required;
        this.description = description;
        this.defaultValue = defaultValue;
    }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    public Boolean getRequired() { return required; }
    public void setRequired(Boolean required) { this.required = required; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public Object getDefaultValue() { return defaultValue; }
    public void setDefaultValue(Object defaultValue) { this.defaultValue = defaultValue; }
}
