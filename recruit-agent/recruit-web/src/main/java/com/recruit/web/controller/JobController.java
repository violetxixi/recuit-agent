package com.recruit.web.controller;

import com.recruit.app.service.JobService;
import com.recruit.common.api.R;
import com.recruit.domain.dto.MatchDtos;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 岗位与 JD 门槛。
 */
@RestController
@RequestMapping("/recruit/jobs")
@RequiredArgsConstructor
public class JobController {

    private final JobService jobService;

    @GetMapping
    @PreAuthorize("hasAuthority('recruit:jd:list')")
    public R<List<MatchDtos.JobVO>> list(@RequestParam(required = false) String status) {
        return R.ok(jobService.list(status));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('recruit:jd:query')")
    public R<MatchDtos.JobVO> detail(@PathVariable Long id) {
        return R.ok(jobService.detail(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('recruit:jd:edit')")
    public R<MatchDtos.JobVO> create(@RequestBody MatchDtos.JobSaveRequest request) {
        return R.ok(jobService.save(request));
    }

    @PutMapping("/{id}/setting")
    @PreAuthorize("hasAuthority('recruit:jd:edit')")
    public R<MatchDtos.JobVO> updateSetting(@PathVariable Long id,
                                            @RequestBody SettingRequest request) {
        return R.ok(jobService.updateSetting(id, request.recommendScore(), request.holdScore(),
                request.degreeRequired(), request.minYears(), request.skills()));
    }

    public record SettingRequest(Integer recommendScore, Integer holdScore, String degreeRequired,
                                 java.math.BigDecimal minYears, List<String> skills) {
    }
}
