package com.recruit.web.controller;

import com.recruit.app.service.DashboardService;
import com.recruit.common.api.R;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 招聘工作台汇总。
 */
@RestController
@RequestMapping("/recruit/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService dashboardService;

    @GetMapping("/summary")
    @PreAuthorize("hasAuthority('recruit:dashboard:view')")
    public R<Map<String, Object>> summary() {
        return R.ok(dashboardService.summary());
    }
}
