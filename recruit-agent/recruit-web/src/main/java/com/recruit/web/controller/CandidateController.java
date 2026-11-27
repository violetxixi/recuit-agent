package com.recruit.web.controller;

import com.recruit.app.service.ResumeParseService;
import com.recruit.common.api.R;
import com.recruit.domain.dto.CandidateDtos;
import com.recruit.domain.dto.ResumeDtos;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 候选人与简历版本：版本列表、合并、拆分。
 */
@RestController
@RequestMapping("/recruit/candidates")
@RequiredArgsConstructor
public class CandidateController {

    private final ResumeParseService resumeParseService;

    @GetMapping("/{id}/resumes")
    @PreAuthorize("hasAuthority('recruit:resume:list')")
    public R<List<ResumeDtos.ResumeVO>> resumes(@PathVariable Long id) {
        return R.ok(resumeParseService.candidateResumes(id));
    }

    @PostMapping("/{id}/merge")
    @PreAuthorize("hasAuthority('recruit:resume:edit')")
    public R<CandidateDtos.SummaryVO> merge(@PathVariable Long id,
                                            @Valid @RequestBody ResumeDtos.CandidateMergeRequest request) {
        return R.ok(resumeParseService.mergeCandidates(id, request));
    }

    @PostMapping("/{id}/split")
    @PreAuthorize("hasAuthority('recruit:resume:edit')")
    public R<CandidateDtos.SummaryVO> split(@PathVariable Long id,
                                            @Valid @RequestBody ResumeDtos.CandidateSplitRequest request) {
        return R.ok(resumeParseService.splitCandidate(id, request));
    }
}
