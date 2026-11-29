package com.recruit.personaltool.controller;

import com.recruit.common.BusinessException;
import com.recruit.common.Result;
import com.recruit.personaltool.dto.PersonalMcpServerSaveRequest;
import com.recruit.personaltool.dto.PersonalMcpServerVO;
import com.recruit.personaltool.dto.PersonalMcpToolVO;
import com.recruit.personaltool.dto.PersonalToolToggleRequest;
import com.recruit.personaltool.service.PersonalMcpServerService;
import com.recruit.personaltool.support.McpServerInfo;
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
 * MCP 服务器管理与工具发现接口。
 * <p>
 * 路径前缀（含 context-path）：/recruit/personal-tools/mcp-servers
 * 用户只能操作自己录入的服务器；凭据返回时统一脱敏为 ****。
 */
@RestController
@RequestMapping("/personal-tools/mcp-servers")
public class PersonalMcpServerController {

    private final PersonalMcpServerService service;

    public PersonalMcpServerController(PersonalMcpServerService service) {
        this.service = service;
    }

    /** 当前用户的 MCP 服务器列表 */
    @GetMapping
    public Result<List<PersonalMcpServerVO>> list() {
        return Result.success(service.list());
    }

    /** 新增 MCP 服务器 */
    @PostMapping
    public Result<PersonalMcpServerVO> create(@RequestBody PersonalMcpServerSaveRequest request) {
        return Result.success(service.create(request));
    }

    /** 服务器详情 */
    @GetMapping("/{id}")
    public Result<PersonalMcpServerVO> detail(@PathVariable Long id) {
        return Result.success(service.get(id));
    }

    /** 编辑 MCP 服务器 */
    @PutMapping("/{id}")
    public Result<PersonalMcpServerVO> update(@PathVariable Long id,
                                              @RequestBody PersonalMcpServerSaveRequest request) {
        return Result.success(service.update(id, request));
    }

    /** 删除 MCP 服务器（仍被个人工具引用时拒绝） */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.success();
    }

    /** 启用/停用服务器 */
    @PutMapping("/{id}/enabled")
    public Result<PersonalMcpServerVO> setEnabled(@PathVariable Long id,
                                                  @RequestBody PersonalToolToggleRequest request) {
        if (request == null || request.getEnabled() == null) {
            throw new BusinessException("enabled 不能为空");
        }
        return Result.success(service.setEnabled(id, request.getEnabled()));
    }

    /** 测试连接（initialize） */
    @PostMapping("/{id}/test")
    public Result<McpServerInfo> test(@PathVariable Long id) {
        return Result.success(service.test(id));
    }

    /** 同步远端工具列表 */
    @PostMapping("/{id}/discover")
    public Result<List<PersonalMcpToolVO>> discover(@PathVariable Long id) {
        return Result.success(service.discover(id));
    }

    /** 已发现的远端工具列表 */
    @GetMapping("/{id}/tools")
    public Result<List<PersonalMcpToolVO>> tools(@PathVariable Long id) {
        return Result.success(service.listTools(id));
    }

    /** 启用/停用某个远端工具 */
    @PutMapping("/{id}/tools/{toolId}/enabled")
    public Result<PersonalMcpToolVO> setToolEnabled(@PathVariable Long id,
                                                    @PathVariable Long toolId,
                                                    @RequestBody PersonalToolToggleRequest request) {
        if (request == null || request.getEnabled() == null) {
            throw new BusinessException("enabled 不能为空");
        }
        return Result.success(service.setToolEnabled(id, toolId, request.getEnabled()));
    }
}
