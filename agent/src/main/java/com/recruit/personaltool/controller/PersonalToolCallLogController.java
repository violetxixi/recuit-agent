package com.recruit.personaltool.controller;

import com.recruit.common.Result;
import com.recruit.conversation.dto.PageResult;
import com.recruit.personaltool.entity.PersonalToolCallLog;
import com.recruit.personaltool.service.PersonalToolCallLogService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 个人工具调用日志查询接口。
 * <p>
 * 路径前缀（含 context-path）：/recruit/personal-tools/logs
 * 只返回当前登录用户的调用记录，用于排障与审计。
 */
@RestController
@RequestMapping("/personal-tools/logs")
public class PersonalToolCallLogController {

    private final PersonalToolCallLogService service;

    public PersonalToolCallLogController(PersonalToolCallLogService service) {
        this.service = service;
    }

    /**
     * 分页查询当前用户的个人工具调用日志。
     *
     * @param toolCode 可选：按工具编码过滤
     * @param success  可选：只看成功/失败
     */
    @GetMapping
    public Result<PageResult<PersonalToolCallLog>> list(
            @RequestParam(required = false) String toolCode,
            @RequestParam(required = false) Boolean success,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return Result.success(service.list(toolCode, success, page, size));
    }
}
