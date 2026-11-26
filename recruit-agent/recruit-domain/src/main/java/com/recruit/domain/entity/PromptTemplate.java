package com.recruit.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("t_recruit_prompt_template")
public class PromptTemplate {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String templateCode;
    private String scene;
    private String version;
    private String systemPrompt;
    private String userPrompt;
    private String outputSchema;
    private String modelParams;
    private String status;
    private Integer abWeight;
}
