package com.recruit.llm.controller;

import com.recruit.common.Result;
import com.recruit.llm.dto.ChatAttachmentVO;
import com.recruit.llm.service.ChatAttachmentService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 聊天附件上传接口（需登录）。
 */
@RestController
@RequestMapping("/llm/attachments")
public class ChatAttachmentController {

    private final ChatAttachmentService service;

    public ChatAttachmentController(ChatAttachmentService service) {
        this.service = service;
    }

    @PostMapping
    public Result<ChatAttachmentVO> upload(@RequestParam("file") MultipartFile file) {
        return Result.success(service.upload(file));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.success();
    }
}
