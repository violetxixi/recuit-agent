package com.recruit.web.controller;

import com.recruit.app.service.MailAccountService;
import com.recruit.common.api.R;
import com.recruit.domain.dto.MailDtos;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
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
 * 邮箱账户管理。
 */
@RestController
@RequestMapping("/recruit/mail/accounts")
@RequiredArgsConstructor
public class MailAccountController {

    private final MailAccountService mailAccountService;

    @GetMapping
    @PreAuthorize("hasAuthority('recruit:mail:list')")
    public R<List<MailDtos.AccountVO>> list() {
        return R.ok(mailAccountService.list());
    }

    @PostMapping
    @PreAuthorize("hasAuthority('recruit:mail:authorize')")
    public R<MailDtos.AccountVO> create(@Valid @RequestBody MailDtos.AccountSaveRequest request,
                                        HttpServletRequest servletRequest) {
        return R.ok(mailAccountService.create(request, clientIp(servletRequest)));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('recruit:mail:edit')")
    public R<MailDtos.AccountVO> update(@PathVariable Long id,
                                        @RequestBody MailDtos.AccountUpdateRequest request) {
        return R.ok(mailAccountService.update(id, request));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('recruit:mail:remove')")
    public R<Void> delete(@PathVariable Long id) {
        mailAccountService.delete(id);
        return R.ok();
    }

    @PostMapping("/{id}/sync")
    @PreAuthorize("hasAuthority('recruit:mail:sync')")
    public R<MailDtos.SyncResult> sync(@PathVariable Long id) {
        return R.ok(mailAccountService.sync(id));
    }

    @GetMapping("/{id}/status")
    @PreAuthorize("hasAuthority('recruit:mail:list')")
    public R<MailDtos.SyncStatusVO> status(@PathVariable Long id) {
        return R.ok(mailAccountService.status(id));
    }

    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
