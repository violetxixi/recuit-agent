package com.recruit.web.controller;

import com.recruit.app.service.McpServerService;
import com.recruit.common.api.R;
import com.recruit.domain.dto.McpDtos;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * MCP Server 注册、发现、授权与健康检查。
 */
@RestController
@RequestMapping("/recruit/mcp")
@RequiredArgsConstructor
public class McpController {

    private final McpServerService mcpServerService;

    @GetMapping("/servers")
    @PreAuthorize("hasAuthority('recruit:mcp:server:list')")
    public R<List<McpDtos.ServerVO>> servers() {
        return R.ok(mcpServerService.list());
    }

    @PostMapping("/servers")
    @PreAuthorize("hasAuthority('recruit:mcp:edit')")
    public R<McpDtos.ServerVO> save(@Valid @RequestBody McpDtos.ServerSaveRequest request) {
        return R.ok(mcpServerService.save(request));
    }

    @DeleteMapping("/servers/{id}")
    @PreAuthorize("hasAuthority('recruit:mcp:edit')")
    public R<Void> remove(@PathVariable Long id) {
        mcpServerService.remove(id);
        return R.ok();
    }

    @PostMapping("/servers/{id}/health")
    @PreAuthorize("hasAuthority('recruit:mcp:edit')")
    public R<McpDtos.ServerVO> health(@PathVariable Long id) {
        return R.ok(mcpServerService.health(id));
    }

    @PostMapping("/servers/{id}/discover")
    @PreAuthorize("hasAuthority('recruit:mcp:edit')")
    public R<McpDtos.DiscoverResult> discover(@PathVariable Long id) {
        return R.ok(mcpServerService.discover(id));
    }

    @GetMapping("/tools")
    @PreAuthorize("hasAuthority('recruit:mcp:server:list')")
    public R<List<McpDtos.ToolVO>> tools(@RequestParam(required = false) Long serverId) {
        return R.ok(mcpServerService.tools(serverId));
    }

    @PostMapping("/tools/{id}/authorize")
    @PreAuthorize("hasAuthority('recruit:mcp:edit')")
    public R<McpDtos.ToolVO> authorize(@PathVariable Long id,
                                       @RequestBody(required = false) McpDtos.AuthorizeRequest request) {
        return R.ok(mcpServerService.authorize(id,
                request == null ? new McpDtos.AuthorizeRequest(null, null, null) : request));
    }

    @PostMapping("/tools/{id}/offline")
    @PreAuthorize("hasAuthority('recruit:mcp:edit')")
    public R<McpDtos.ToolVO> offline(@PathVariable Long id) {
        return R.ok(mcpServerService.offline(id));
    }

    /**
     * 统一资产列表（P1 FR-MCP-02）：工具 / 资源 / 提示词。
     */
    @GetMapping("/assets")
    @PreAuthorize("hasAuthority('recruit:mcp:server:list')")
    public R<List<McpDtos.AssetVO>> assets(@RequestParam(required = false) Long serverId,
                                           @RequestParam(required = false) String type) {
        return R.ok(mcpServerService.assets(serverId, type));
    }

    @PostMapping("/assets/{id}/authorize")
    @PreAuthorize("hasAuthority('recruit:mcp:edit')")
    public R<McpDtos.ToolVO> authorizeAsset(@PathVariable Long id,
                                            @RequestBody(required = false) McpDtos.AuthorizeRequest request) {
        return R.ok(mcpServerService.authorize(id,
                request == null ? new McpDtos.AuthorizeRequest(null, null, null) : request));
    }

    @PostMapping("/assets/{id}/offline")
    @PreAuthorize("hasAuthority('recruit:mcp:edit')")
    public R<McpDtos.ToolVO> offlineAsset(@PathVariable Long id) {
        return R.ok(mcpServerService.offline(id));
    }
}
