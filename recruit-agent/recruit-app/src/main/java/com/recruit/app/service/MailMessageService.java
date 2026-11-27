package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.recruit.common.api.PageResult;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.common.util.JsonUtil;
import com.recruit.domain.dto.MailDtos;
import com.recruit.domain.entity.Job;
import com.recruit.domain.entity.MailAttachment;
import com.recruit.domain.entity.MailMessage;
import com.recruit.domain.entity.Resume;
import com.recruit.domain.enums.MailStatus;
import com.recruit.infra.mapper.JobMapper;
import com.recruit.infra.mapper.MailAttachmentMapper;
import com.recruit.infra.mapper.MailMessageMapper;
import com.recruit.infra.mapper.ResumeMapper;
import com.recruit.infra.storage.StorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 邮件监理查询与人工改判。
 */
@Service
@RequiredArgsConstructor
public class MailMessageService {

    private final MailMessageMapper mailMessageMapper;
    private final MailAttachmentMapper mailAttachmentMapper;
    private final ResumeMapper resumeMapper;
    private final JobMapper jobMapper;
    private final ResumeParseService resumeParseService;
    private final StorageService storageService;
    private final DataScopeService dataScopeService;

    public PageResult<MailDtos.MailVO> page(MailDtos.MailQuery query) {
        int pageNum = query.pageNum() == null ? 1 : query.pageNum();
        int pageSize = query.pageSize() == null ? 10 : query.pageSize();
        LambdaQueryWrapper<MailMessage> wrapper = new LambdaQueryWrapper<MailMessage>()
                .eq(MailMessage::getDelFlag, "0")
                .eq(StringUtils.hasText(query.classifyStatus()), MailMessage::getClassifyStatus, query.classifyStatus())
                .eq(query.jobId() != null, MailMessage::getJobId, query.jobId())
                .eq(query.accountId() != null, MailMessage::getAccountId, query.accountId())
                .like(StringUtils.hasText(query.fromAddr()), MailMessage::getFromAddr, query.fromAddr())
                .and(StringUtils.hasText(query.keyword()), w -> w
                        .like(MailMessage::getSubject, query.keyword())
                        .or().like(MailMessage::getBodyText, query.keyword()))
                .ge(StringUtils.hasText(query.startTime()), MailMessage::getReceivedTime, query.startTime())
                .le(StringUtils.hasText(query.endTime()), MailMessage::getReceivedTime, query.endTime())
                .like(StringUtils.hasText(query.tag()), MailMessage::getTagsJson, query.tag())
                .eq(StringUtils.hasText(query.hasAttachment()), MailMessage::getHasAttachment,
                        query.hasAttachment())
                .orderByDesc(MailMessage::getReceivedTime);
        dataScopeService.applyByMailAccount(wrapper, MailMessage::getAccountId);
        Page<MailMessage> page = mailMessageMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        List<MailDtos.MailVO> rows = page.getRecords().stream().map(this::toVo).toList();
        return PageResult.of(rows, page.getTotal(), pageNum, pageSize);
    }

    public MailDtos.MailDetailVO detail(Long id) {
        MailMessage mail = requireMail(id);
        List<MailAttachment> attachments = mailAttachmentMapper.selectList(
                new LambdaQueryWrapper<MailAttachment>().eq(MailAttachment::getMailId, id));
        List<MailDtos.AttachmentVO> attachmentVos = attachments.stream()
                .map(a -> new MailDtos.AttachmentVO(a.getId(), a.getFileName(), a.getFileExt(),
                        a.getMimeType(), a.getFileSize(), a.getIsPrimaryResume(), a.getParseStatus()))
                .toList();
        List<MailDtos.TimelineVO> timeline = new ArrayList<>();
        timeline.add(new MailDtos.TimelineVO("RECEIVED", "SUCCESS", "邮件已同步", mail.getReceivedTime()));
        timeline.add(new MailDtos.TimelineVO("CLASSIFY", mail.getClassifyStatus(),
                mail.getClassifyReason(), null));
        if (mail.getCandidateId() != null) {
            timeline.add(new MailDtos.TimelineVO("RESUME", "PARSED", "已生成候选人简历", null));
        }
        return new MailDtos.MailDetailVO(toVo(mail), mail.getBodyText(), attachmentVos, timeline);
    }

    @Transactional
    public MailDtos.MailVO reclassify(Long id, MailDtos.ClassifyRequest request) {
        MailMessage mail = requireMail(id);
        mail.setClassifyStatus(request.classifyStatus());
        mail.setClassifyReason(StringUtils.hasText(request.reason())
                ? request.reason() : "人工改判：" + request.classifyStatus());
        if (request.jobId() != null) {
            mail.setJobId(request.jobId());
        }
        mailMessageMapper.updateById(mail);
        if (MailStatus.RESUME.name().equals(request.classifyStatus()) && mail.getCandidateId() == null) {
            resumeParseService.parseMail(mail.getId(), com.recruit.common.security.SecurityUtils.userId());
        }
        return toVo(requireMail(id));
    }

    @Transactional
    public MailDtos.MailVO updateTags(Long id, MailDtos.TagUpdateRequest request) {
        MailMessage mail = requireMail(id);
        List<String> tags = request.tags() == null ? List.of() : request.tags().stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .distinct()
                .limit(10)
                .toList();
        mailMessageMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<MailMessage>()
                .eq(MailMessage::getId, mail.getId())
                .set(MailMessage::getTagsJson, tags.isEmpty() ? null : JsonUtil.safeJson(tags)));
        mail.setTagsJson(tags.isEmpty() ? null : JsonUtil.safeJson(tags));
        return toVo(mail);
    }

    /**
     * 邮件批量操作（FR-MAIL-06）：批量改判 / 打标签 / 归档，逐条执行且单条失败不阻断。
     */
    public MailDtos.BatchMailResult batch(MailDtos.BatchMailRequest request) {
        List<Long> ids = request.ids().stream().filter(java.util.Objects::nonNull)
                .distinct().limit(100).toList();
        if (ids.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请选择要操作的邮件");
        }
        String action = request.action() == null ? "" : request.action().toUpperCase();
        if (!List.of("RECLASSIFY", "TAG_ADD", "TAG_REMOVE", "ARCHIVE").contains(action)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "不支持的批量动作: " + request.action());
        }
        if ("RECLASSIFY".equals(action) && !StringUtils.hasText(request.classifyStatus())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "批量改判需要指定目标分类");
        }
        if (("TAG_ADD".equals(action) || "TAG_REMOVE".equals(action))
                && (request.tags() == null || request.tags().isEmpty())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "批量标签操作需要指定标签");
        }
        List<MailDtos.BatchMailItem> items = new ArrayList<>();
        int success = 0;
        int failed = 0;
        for (Long id : ids) {
            try {
                switch (action) {
                    case "RECLASSIFY" -> reclassify(id, new MailDtos.ClassifyRequest(
                            request.classifyStatus(), request.jobId(), request.reason()));
                    case "ARCHIVE" -> archive(id);
                    case "TAG_ADD" -> mergeTags(id, request.tags(), true);
                    case "TAG_REMOVE" -> mergeTags(id, request.tags(), false);
                    default -> throw new BizException(ErrorCode.BAD_REQUEST, "不支持的批量动作");
                }
                success++;
                items.add(new MailDtos.BatchMailItem(id, "SUCCESS", "处理成功"));
            } catch (Exception e) {
                failed++;
                items.add(new MailDtos.BatchMailItem(id, "FAILED", e.getMessage()));
            }
        }
        return new MailDtos.BatchMailResult(ids.size(), success, failed, items);
    }

    private void archive(Long id) {
        MailMessage mail = requireMail(id);
        mailMessageMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<MailMessage>()
                .eq(MailMessage::getId, mail.getId())
                .set(MailMessage::getClassifyStatus, MailStatus.ARCHIVED.name()));
    }

    private void mergeTags(Long id, List<String> input, boolean add) {
        MailMessage mail = requireMail(id);
        List<String> tags = new ArrayList<>(parseTags(mail.getTagsJson()));
        for (String tag : input) {
            if (!StringUtils.hasText(tag)) {
                continue;
            }
            String value = tag.trim();
            if (add && !tags.contains(value)) {
                tags.add(value);
            } else if (!add) {
                tags.remove(value);
            }
        }
        updateTags(id, new MailDtos.TagUpdateRequest(tags));
    }

    public byte[] downloadAttachment(Long attachmentId) {
        MailAttachment attachment = mailAttachmentMapper.selectById(attachmentId);
        if (attachment == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "附件不存在");
        }
        return storageService.read(attachment.getStoragePath());
    }

    public MailAttachment requireAttachment(Long attachmentId) {
        MailAttachment attachment = mailAttachmentMapper.selectById(attachmentId);
        if (attachment == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "附件不存在");
        }
        return attachment;
    }

    public MailMessage requireMail(Long id) {
        MailMessage mail = mailMessageMapper.selectById(id);
        if (mail == null) {
            throw new BizException(ErrorCode.RECRUIT_EMAIL_NOT_FOUND);
        }
        dataScopeService.assertMailAccount(mail.getAccountId());
        return mail;
    }

    private MailDtos.MailVO toVo(MailMessage mail) {
        String jobTitle = null;
        if (mail.getJobId() != null) {
            Job job = jobMapper.selectById(mail.getJobId());
            jobTitle = job == null ? null : job.getTitle();
        }
        Long resumeId = null;
        if (mail.getCandidateId() != null) {
            Resume resume = resumeMapper.selectOne(new LambdaQueryWrapper<Resume>()
                    .eq(Resume::getCandidateId, mail.getCandidateId())
                    .eq(Resume::getIsCurrent, "1")
                    .last("LIMIT 1"));
            resumeId = resume == null ? null : resume.getId();
        }
        boolean canParse = MailStatus.RESUME.name().equals(mail.getClassifyStatus())
                && mail.getCandidateId() == null && "1".equals(mail.getHasAttachment());
        return new MailDtos.MailVO(mail.getId(), mail.getAccountId(), mail.getSubject(), mail.getFromAddr(),
                mail.getFromName(), mail.getReceivedTime(), mail.getHasAttachment(), mail.getClassifyStatus(),
                mail.getClassifyConfidence(), mail.getClassifyReason(), mail.getJobId(), jobTitle,
                mail.getCandidateId(), resumeId, canParse, parseTags(mail.getTagsJson()));
    }

    private List<String> parseTags(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return JsonUtil.mapper().readValue(json, new TypeReference<List<String>>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }
}
