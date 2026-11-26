package com.recruit.web.controller;

import com.recruit.app.service.ResumeParseService;
import com.recruit.common.api.PageResult;
import com.recruit.common.api.R;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.domain.dto.ResumeDtos;
import com.recruit.infra.ocr.OcrProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * 简历与候选人。
 */
@RestController
@RequestMapping("/recruit/resumes")
@RequiredArgsConstructor
public class ResumeController {

    private final ResumeParseService resumeParseService;
    private final OcrProvider ocrProvider;

    /**
     * 图片简历 OCR 入口（P1 扩展点）。未配置 OCR 服务时返回明确提示。
     */
    @PostMapping(value = "/ocr", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('recruit:resume:ocr')")
    public R<Map<String, Object>> ocr(@RequestParam("file") MultipartFile file) {
        if (!ocrProvider.available()) {
            throw new BizException(ErrorCode.SERVICE_UNAVAILABLE,
                    "OCR 未启用，请配置 OCR 服务或人工补录简历");
        }
        try {
            String text = ocrProvider.extract(file.getBytes(), file.getContentType());
            if (text == null || text.isBlank()) {
                throw new BizException(ErrorCode.SERVICE_UNAVAILABLE, "OCR 未识别到文本，请人工复核");
            }
            return R.ok(Map.of("text", text, "fileName", String.valueOf(file.getOriginalFilename())));
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(ErrorCode.INTERNAL, "OCR 识别失败: " + e.getMessage());
        }
    }

    @GetMapping
    @PreAuthorize("hasAuthority('recruit:resume:list')")
    public R<PageResult<ResumeDtos.ResumeVO>> page(@RequestParam(required = false) String keyword,
                                                   @RequestParam(required = false) String parseStatus,
                                                   @RequestParam(defaultValue = "1") Integer pageNum,
                                                   @RequestParam(defaultValue = "10") Integer pageSize) {
        return R.ok(resumeParseService.page(keyword, parseStatus, pageNum, pageSize));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('recruit:resume:query')")
    public R<ResumeDtos.ResumeDetailVO> detail(@PathVariable Long id) {
        return R.ok(resumeParseService.detail(id));
    }

    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasAuthority('recruit:resume:confirm')")
    public R<ResumeDtos.ParseResultVO> confirm(@PathVariable Long id,
                                               @RequestBody(required = false) ResumeDtos.ResumeUpdateRequest request) {
        return R.ok(resumeParseService.confirm(id, request,
                com.recruit.common.security.SecurityUtils.userId()));
    }
}
