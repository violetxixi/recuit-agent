package com.recruit.web.controller;

import com.recruit.app.service.MatchBatchService;
import com.recruit.app.service.MatchService;
import com.recruit.common.api.PageResult;
import com.recruit.common.api.R;
import com.recruit.domain.dto.BatchDtos;
import com.recruit.domain.dto.MatchDtos;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 匹配评分与人工决策。
 */
@RestController
@RequestMapping("/recruit/matches")
@RequiredArgsConstructor
public class MatchController {

    private final MatchService matchService;
    private final MatchBatchService matchBatchService;

    @PostMapping("/run")
    @PreAuthorize("hasAuthority('recruit:match:run')")
    public R<MatchDtos.MatchTaskVO> run(@Valid @RequestBody MatchDtos.MatchRunRequest request) {
        return R.ok(matchService.run(request));
    }

    @PostMapping("/batch")
    @PreAuthorize("hasAuthority('recruit:match:run')")
    public R<BatchDtos.BatchMatchResult> batch(@Valid @RequestBody BatchDtos.BatchMatchRequest request) {
        return R.ok(matchBatchService.runBatch(request));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('recruit:match:list')")
    public R<PageResult<MatchDtos.MatchVO>> page(@RequestParam(required = false) Long jobId,
                                                 @RequestParam(required = false) String decision,
                                                 @RequestParam(defaultValue = "1") Integer pageNum,
                                                 @RequestParam(defaultValue = "10") Integer pageSize) {
        return R.ok(matchService.page(jobId, decision, pageNum, pageSize));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('recruit:match:query')")
    public R<MatchDtos.MatchDetailVO> detail(@PathVariable Long id) {
        return R.ok(matchService.detail(id));
    }

    @PostMapping("/{id}/decision")
    @PreAuthorize("hasAuthority('recruit:match:decide')")
    public R<MatchDtos.MatchVO> decide(@PathVariable Long id,
                                       @Valid @RequestBody MatchDtos.DecisionRequest request) {
        return R.ok(matchService.decide(id, request));
    }
}
