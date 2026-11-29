package com.recruit.personaltool.controller;

import com.recruit.common.BusinessException;
import com.recruit.common.Result;
import com.recruit.personaltool.dto.PersonalToolSaveRequest;
import com.recruit.personaltool.dto.PersonalToolTestRequest;
import com.recruit.personaltool.dto.PersonalToolToggleRequest;
import com.recruit.personaltool.dto.PersonalToolVO;
import com.recruit.personaltool.service.PersonalToolService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 个人工具管理接口。
 * <p>
 * 路径前缀（含 context-path）：/recruit/personal-tools
 * 全部需要登录；用户身份只从 JWT 解析，Service 层按 user_id 做行级校验，
 * 确保只能查看/编辑/删除自己的个人工具（ROOT 亦无越权权限）。
 */
@RestController
@RequestMapping("/personal-tools")
public class PersonalToolController {

    private final PersonalToolService service;

    public PersonalToolController(PersonalToolService service) {
        this.service = service;
    }

    /** 当前用户的个人工具列表 */
    @GetMapping
    public Result<List<PersonalToolVO>> list() {
        return Result.success(service.list());
    }

    /** 新增个人工具（HTTP / MCP / FUNCTION） */
    @PostMapping
    public Result<PersonalToolVO> create(@RequestBody PersonalToolSaveRequest request) {
        return Result.success(service.create(request));
    }

    /** 工具详情 */
    @GetMapping("/{id}")
    public Result<PersonalToolVO> detail(@PathVariable Long id) {
        return Result.success(service.get(id));
    }

    /** 编辑个人工具 */
    @PutMapping("/{id}")
    public Result<PersonalToolVO> update(@PathVariable Long id,
                                         @RequestBody PersonalToolSaveRequest request) {
        return Result.success(service.update(id, request));
    }

    /** 删除个人工具 */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.success();
    }

    /** 启用/停用个人工具 */
    @PutMapping("/{id}/enabled")
    public Result<PersonalToolVO> setEnabled(@PathVariable Long id,
                                             @RequestBody PersonalToolToggleRequest request) {
        if (request == null || request.getEnabled() == null) {
            throw new BusinessException("enabled 不能为空");
        }
        return Result.success(service.setEnabled(id, request.getEnabled()));
    }

    /** 测试调用：不入确认队列、不要求启用，真实执行一次并返回结果 */
    @PostMapping("/{id}/test")
    public Result<Object> test(@PathVariable Long id,
                               @RequestBody(required = false) PersonalToolTestRequest request) {
        return Result.success(service.test(id, request == null ? null : request.getArgs()));
    }
}
