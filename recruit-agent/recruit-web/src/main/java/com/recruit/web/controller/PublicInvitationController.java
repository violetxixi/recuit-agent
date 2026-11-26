package com.recruit.web.controller;

import com.recruit.app.service.PublicInvitationService;
import com.recruit.common.api.R;
import com.recruit.domain.dto.PublicDtos;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 候选人只读确认页（无需登录，凭令牌访问）。
 */
@RestController
@RequestMapping("/recruit/public/invitations")
@RequiredArgsConstructor
public class PublicInvitationController {

    private final PublicInvitationService publicInvitationService;

    @GetMapping("/{token}")
    public R<PublicDtos.PublicInvitationVO> view(@PathVariable String token) {
        return R.ok(publicInvitationService.view(token));
    }

    @PostMapping("/{token}/respond")
    public R<PublicDtos.RespondResult> respond(@PathVariable String token,
                                               @Valid @RequestBody PublicDtos.RespondRequest request) {
        return R.ok(publicInvitationService.respond(token, request));
    }
}
