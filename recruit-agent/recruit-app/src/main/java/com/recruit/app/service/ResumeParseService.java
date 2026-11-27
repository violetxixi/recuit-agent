package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.app.support.ResumeRuleParser;
import com.recruit.common.api.PageResult;
import com.recruit.common.crypto.AesCipher;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.common.util.JsonUtil;
import com.recruit.common.util.MaskUtil;
import com.recruit.domain.dto.CandidateDtos;
import com.recruit.domain.dto.ResumeDtos;
import com.recruit.domain.entity.Candidate;
import com.recruit.domain.entity.MailAttachment;
import com.recruit.domain.entity.MailMessage;
import com.recruit.domain.entity.PromptTemplate;
import com.recruit.domain.entity.Resume;
import com.recruit.domain.enums.MailStatus;
import com.recruit.domain.enums.ResumeStatus;
import com.recruit.infra.doc.DocumentTextExtractor;
import com.recruit.infra.llm.LlmClient;
import com.recruit.infra.ocr.OcrProvider;
import com.recruit.infra.mapper.CandidateMapper;
import com.recruit.infra.mapper.MailAttachmentMapper;
import com.recruit.infra.mapper.MailMessageMapper;
import com.recruit.infra.mapper.PromptTemplateMapper;
import com.recruit.infra.mapper.ResumeMapper;
import com.recruit.infra.storage.StorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 简历解析与复核实务。
 * 优先 LLM 结构化解析，未配置/失败时降级为规则解析，并在模型字段中标记。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ResumeParseService {

    private final ResumeMapper resumeMapper;
    private final CandidateMapper candidateMapper;
    private final MailMessageMapper mailMessageMapper;
    private final MailAttachmentMapper mailAttachmentMapper;
    private final com.recruit.infra.mapper.UserMapper userMapper;
    private final PromptTemplateMapper promptTemplateMapper;
    private final com.recruit.infra.mapper.MatchMapper matchMapper;
    private final StorageService storageService;
    private final DocumentTextExtractor textExtractor;
    private final LlmClient llmClient;
    private final AesCipher aesCipher;
    private final AuditService auditService;
    private final OcrProvider ocrProvider;
    private final DataScopeService dataScopeService;

    @Transactional
    public ResumeDtos.ParseResultVO parseMail(Long mailId, Long ownerUserId) {
        MailMessage mail = mailMessageMapper.selectById(mailId);
        if (mail == null) {
            throw new BizException(ErrorCode.RECRUIT_EMAIL_NOT_FOUND);
        }
        List<MailAttachment> attachments = mailAttachmentMapper.selectList(
                new LambdaQueryWrapper<MailAttachment>().eq(MailAttachment::getMailId, mailId));
        MailAttachment primary = attachments.stream()
                .filter(a -> "1".equals(a.getIsPrimaryResume()))
                .findFirst()
                .orElse(attachments.stream().findFirst().orElse(null));

        String text = null;
        Long attachmentId = null;
        String fileHash = null;
        byte[] attachmentContent = null;
        if (primary != null) {
            byte[] content = safeRead(primary.getStoragePath());
            if (content != null) {
                attachmentContent = content;
                text = textExtractor.extract(content, primary.getFileName());
                attachmentId = primary.getId();
                fileHash = primary.getSha256();
            }
        }
        // 图片简历：文本抽取为空时走可配置 OCR（P1 FR-RESUME-04）
        if (!StringUtils.hasText(text) && attachmentContent != null && isImage(primary)
                && ocrProvider.available()) {
            text = ocrProvider.extract(attachmentContent, primary.getMimeType());
        }
        if (!StringUtils.hasText(text)) {
            text = mail.getBodyText();
        }
        if (!StringUtils.hasText(text)) {
            updateMail(mail, MailStatus.PARSE_FAILED, null, "未提取到可解析文本");
            throw new BizException(ErrorCode.BAD_REQUEST, "未提取到可解析文本，请人工录入");
        }

        ResumeRuleParser.ParsedResume parsed = ResumeRuleParser.parse(text, mail.getFromName());
        String model = "rule-based";
        String promptVersion = "RESUME_PARSE@v1.0.0";

        Optional<PromptTemplate> template = activePrompt("RESUME_PARSE");
        if (llmClient.available() && template.isPresent()) {
            PromptTemplate prompt = template.get();
            promptVersion = prompt.getTemplateCode() + "@" + prompt.getVersion();
            String userPrompt = prompt.getUserPrompt().replace("${resumeText}", truncate(text, 12000));
            Optional<String> json = llmClient.completeJson(prompt.getSystemPrompt(), userPrompt);
            if (json.isPresent()) {
                mergeLlm(parsed, json.get());
                model = llmClient.model();
            }
        }

        Candidate candidate = upsertCandidate(parsed, mail, ownerUserId);
        Resume resume = saveResume(candidate, mail, attachmentId, fileHash, parsed, model, promptVersion);
        updateMail(mail, MailStatus.PARSED, candidate.getId(), null);
        if (primary != null) {
            primary.setParseStatus("SUCCESS");
            mailAttachmentMapper.updateById(primary);
        }
        return new ResumeDtos.ParseResultVO(resume.getId(), candidate.getId(),
                resume.getParseStatus(), "解析完成");
    }

    public PageResult<ResumeDtos.ResumeVO> page(String keyword, String parseStatus, int pageNum, int pageSize) {
        LambdaQueryWrapper<Resume> wrapper = new LambdaQueryWrapper<Resume>()
                .eq(Resume::getIsCurrent, "1")
                .eq(StringUtils.hasText(parseStatus), Resume::getParseStatus, parseStatus)
                .like(StringUtils.hasText(keyword), Resume::getName, keyword)
                .orderByDesc(Resume::getId);
        dataScopeService.applyByCandidate(wrapper, Resume::getCandidateId);
        Page<Resume> page = resumeMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        List<ResumeDtos.ResumeVO> rows = page.getRecords().stream().map(this::toResumeVo).toList();
        return PageResult.of(rows, page.getTotal(), pageNum, pageSize);
    }

    public List<ResumeDtos.ResumeVO> candidateResumes(Long candidateId) {
        Candidate candidate = candidateMapper.selectById(candidateId);
        if (candidate == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "候选人不存在");
        }
        dataScopeService.assertCandidate(candidateId);
        return resumeMapper.selectList(new LambdaQueryWrapper<Resume>()
                        .eq(Resume::getCandidateId, candidateId)
                        .orderByDesc(Resume::getId))
                .stream().map(this::toResumeVo).toList();
    }

    private ResumeDtos.ResumeVO toResumeVo(Resume resume) {
        Candidate candidate = candidateMapper.selectById(resume.getCandidateId());
        return new ResumeDtos.ResumeVO(resume.getId(), resume.getCandidateId(),
                resume.getName(), resume.getCity(), resume.getJobIntention(),
                candidate == null ? null : candidate.getYearsOfExperience(),
                candidate == null ? null : candidate.getHighestDegree(),
                candidate == null ? null : candidate.getSchool(),
                parseSkills(resume.getSkillTags()),
                resume.getParseStatus(), confidenceAvg(resume), resume.getSourceType(),
                resume.getCreateTime(), resume.getMailId());
    }

    public ResumeDtos.ResumeDetailVO detail(Long resumeId) {
        Resume resume = requireResume(resumeId);
        Candidate candidate = candidateMapper.selectById(resume.getCandidateId());
        List<String> skills = parseSkills(resume.getSkillTags());
        return new ResumeDtos.ResumeDetailVO(resume.getId(), resume.getCandidateId(), resume.getName(),
                resume.getPhoneMask(), resume.getEmailMask(), resume.getCity(), resume.getJobIntention(),
                candidate == null ? null : candidate.getHighestDegree(),
                candidate == null ? null : candidate.getSchool(),
                candidate == null ? null : candidate.getYearsOfExperience(),
                candidate == null ? null : candidate.getCurrentCompany(),
                candidate == null ? null : candidate.getCurrentTitle(),
                skills, JsonUtil.toMapList(resume.getEducationJson()),
                JsonUtil.toMapList(resume.getWorkJson()), JsonUtil.toMapList(resume.getProjectJson()),
                JsonUtil.toMap(resume.getConfidenceJson()), JsonUtil.toMapList(resume.getEvidenceJson()),
                resume.getParseStatus(), resume.getRawText(), resume.getModelName(),
                resume.getPromptVersion(), resume.getParseTime());
    }

    @Transactional
    public ResumeDtos.ParseResultVO confirm(Long resumeId, ResumeDtos.ResumeUpdateRequest request, Long userId) {
        Resume resume = requireResume(resumeId);
        if (request != null) {
            if (StringUtils.hasText(request.name())) {
                resume.setName(request.name());
            }
            if (StringUtils.hasText(request.phone())) {
                resume.setPhoneEnc(aesCipher.encrypt(request.phone()));
                resume.setPhoneMask(MaskUtil.maskPhone(request.phone()));
            }
            if (StringUtils.hasText(request.email())) {
                resume.setEmailEnc(aesCipher.encrypt(request.email()));
                resume.setEmailMask(MaskUtil.maskEmail(request.email()));
            }
            resume.setCity(request.city() == null ? resume.getCity() : request.city());
            resume.setJobIntention(request.jobIntention() == null ? resume.getJobIntention() : request.jobIntention());
            if (request.skills() != null) {
                resume.setSkillTags(JsonUtil.safeJson(request.skills()));
            }
        }
        resume.setParseStatus(ResumeStatus.CONFIRMED.name());
        resumeMapper.updateById(resume);

        Candidate candidate = candidateMapper.selectById(resume.getCandidateId());
        if (candidate != null) {
            candidate.setName(resume.getName());
            candidate.setCity(resume.getCity());
            candidate.setStatus("SCREENING");
            candidate.setOwnerUserId(candidate.getOwnerUserId() == null ? userId : candidate.getOwnerUserId());
            candidateMapper.updateById(candidate);
        }
        return new ResumeDtos.ParseResultVO(resume.getId(), resume.getCandidateId(), resume.getParseStatus(), "已复核确认");
    }

    /**
     * 人工修正简历字段（FR-RESUME-03）：记录修改前后值；已确认版本被修改后回退 SUCCESS，需重新确认。
     */
    @Transactional
    public ResumeDtos.ResumeDetailVO edit(Long resumeId, ResumeDtos.ResumeEditRequest request, Long userId) {
        Resume resume = requireResume(resumeId);
        java.util.Map<String, Object> changes = new java.util.LinkedHashMap<>();
        if (StringUtils.hasText(request.name()) && !request.name().equals(resume.getName())) {
            changes.put("name", List.of(str(resume.getName()), request.name()));
            resume.setName(request.name());
        }
        if (StringUtils.hasText(request.phone())) {
            String mask = MaskUtil.maskPhone(request.phone());
            if (!mask.equals(resume.getPhoneMask())) {
                changes.put("phone", List.of(str(resume.getPhoneMask()), mask));
            }
            resume.setPhoneEnc(aesCipher.encrypt(request.phone()));
            resume.setPhoneMask(mask);
        }
        if (StringUtils.hasText(request.email())) {
            String mask = MaskUtil.maskEmail(request.email());
            if (!mask.equals(resume.getEmailMask())) {
                changes.put("email", List.of(str(resume.getEmailMask()), mask));
            }
            resume.setEmailEnc(aesCipher.encrypt(request.email()));
            resume.setEmailMask(mask);
        }
        if (request.city() != null && !request.city().equals(resume.getCity())) {
            changes.put("city", List.of(str(resume.getCity()), request.city()));
            resume.setCity(request.city());
        }
        if (request.jobIntention() != null && !request.jobIntention().equals(resume.getJobIntention())) {
            changes.put("jobIntention", List.of(str(resume.getJobIntention()), request.jobIntention()));
            resume.setJobIntention(request.jobIntention());
        }
        if (request.skills() != null) {
            changes.put("skills", request.skills());
            resume.setSkillTags(JsonUtil.safeJson(request.skills()));
        }
        if (request.education() != null) {
            resume.setEducationJson(JsonUtil.safeJson(request.education()));
        }
        if (request.work() != null) {
            resume.setWorkJson(JsonUtil.safeJson(request.work()));
        }
        if (request.project() != null) {
            resume.setProjectJson(JsonUtil.safeJson(request.project()));
        }
        if (ResumeStatus.CONFIRMED.name().equals(resume.getParseStatus())) {
            resume.setParseStatus(ResumeStatus.SUCCESS.name());
        }
        resumeMapper.updateById(resume);

        Candidate candidate = candidateMapper.selectById(resume.getCandidateId());
        if (candidate != null && StringUtils.hasText(resume.getName())) {
            candidate.setName(resume.getName());
            candidate.setCity(resume.getCity());
            candidateMapper.updateById(candidate);
        }
        auditService.record("RESUME", "EDIT", "RESUME", String.valueOf(resumeId), "SUCCESS",
                java.util.Map.of("operator", String.valueOf(userId), "changes", changes), null);
        return detail(resumeId);
    }

    /**
     * 重新解析：复用来源邮件，生成新的简历版本，旧版本置 SUPERSEDED。
     */
    public ResumeDtos.ParseResultVO reparse(Long resumeId) {
        Resume resume = requireResume(resumeId);
        if (resume.getMailId() == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "该简历没有邮件来源，无法重新解析，请使用人工录入");
        }
        return parseMail(resume.getMailId(), com.recruit.common.security.SecurityUtils.userId());
    }

    /**
     * 批量重新解析（FR-RESUME-05）：逐条独立执行，单条失败不阻断其余记录。
     */
    public ResumeDtos.BatchReparseResult reparseBatch(List<Long> resumeIds) {
        if (resumeIds == null || resumeIds.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请选择要重新解析的简历");
        }
        List<Long> ids = resumeIds.stream().filter(java.util.Objects::nonNull).distinct().limit(100).toList();
        if (ids.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请选择要重新解析的简历");
        }
        List<ResumeDtos.BatchReparseItem> items = new ArrayList<>();
        int success = 0;
        int failed = 0;
        for (Long resumeId : ids) {
            try {
                ResumeDtos.ParseResultVO result = reparse(resumeId);
                success++;
                items.add(new ResumeDtos.BatchReparseItem(resumeId, result.resumeId(),
                        result.parseStatus(), result.message()));
            } catch (Exception e) {
                failed++;
                items.add(new ResumeDtos.BatchReparseItem(resumeId, null, "FAILED", e.getMessage()));
            }
        }
        auditService.record("RESUME", "BATCH_REPARSE", "RESUME", null, "SUCCESS",
                Map.of("total", ids.size(), "success", success, "failed", failed), null);
        return new ResumeDtos.BatchReparseResult(ids.size(), success, failed, items);
    }

    /**
     * 人工录入：解析失败或无邮件来源时兜底，生成 source_type=MANUAL 的版本。
     */
    @Transactional
    public ResumeDtos.ParseResultVO manual(ResumeDtos.ResumeManualRequest request, Long userId) {
        if (!StringUtils.hasText(request.name())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "姓名不能为空");
        }
        if (!StringUtils.hasText(request.phone()) && !StringUtils.hasText(request.email())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请至少填写手机号或邮箱");
        }
        Candidate candidate = request.candidateId() == null ? null : candidateMapper.selectById(request.candidateId());
        if (candidate == null) {
            candidate = findCandidate(request.phone(), request.email());
        }
        if (candidate == null) {
            candidate = new Candidate();
            candidate.setName(request.name());
            candidate.setCity(request.city());
            candidate.setJobIntention(request.jobIntention());
            candidate.setSkillTags(JsonUtil.safeJson(request.skills() == null ? List.of() : request.skills()));
            candidate.setResumeSource("MANUAL");
            candidate.setStatus("NEW");
            candidate.setOwnerUserId(userId);
            candidate.setDedupeKey(MaskUtil.sha256(request.name()
                    + (request.phone() == null ? "" : request.phone())
                    + (request.email() == null ? "" : request.email())));
            fillSensitive(candidate, request.phone(), request.email());
            candidateMapper.insert(candidate);
        } else {
            fillSensitive(candidate, request.phone(), request.email());
            candidate.setName(request.name());
            candidateMapper.updateById(candidate);
        }

        supersedeCurrent(candidate.getId());
        int version = resumeMapper.selectCount(new LambdaQueryWrapper<Resume>()
                .eq(Resume::getCandidateId, candidate.getId())).intValue() + 1;
        Resume resume = new Resume();
        resume.setCandidateId(candidate.getId());
        resume.setSourceType("MANUAL");
        resume.setVersionNo(version);
        resume.setIsCurrent("1");
        resume.setParseStatus(ResumeStatus.MANUAL.name());
        resume.setName(request.name());
        resume.setCity(request.city());
        resume.setJobIntention(request.jobIntention());
        resume.setSkillTags(JsonUtil.safeJson(request.skills() == null ? List.of() : request.skills()));
        resume.setEducationJson("[]");
        resume.setWorkJson("[]");
        resume.setProjectJson("[]");
        resume.setConfidenceJson(JsonUtil.safeJson(java.util.Map.of("name", 1.0, "phone", 1.0, "email", 1.0)));
        resume.setEvidenceJson("[]");
        resume.setRawText(truncate(request.rawText(), 20000));
        resume.setTextHash(MaskUtil.sha256(str(request.rawText())));
        resume.setModelName("manual");
        resume.setPromptVersion("MANUAL@v1.0.0");
        resume.setParseTime(LocalDateTime.now());
        resume.setDelFlag("0");
        fillResumeSensitive(resume, request.phone(), request.email());
        resumeMapper.insert(resume);
        auditService.record("RESUME", "MANUAL", "RESUME", String.valueOf(resume.getId()), "SUCCESS",
                java.util.Map.of("candidateId", candidate.getId()), null);
        return new ResumeDtos.ParseResultVO(resume.getId(), candidate.getId(), resume.getParseStatus(), "人工录入完成");
    }

    /**
     * 合并重复候选人（FR-RESUME-02 AC-05 反向操作）：简历版本与匹配记录归属目标候选人，源候选人标记合并。
     */
    @Transactional
    public CandidateDtos.SummaryVO mergeCandidates(Long sourceId, ResumeDtos.CandidateMergeRequest request) {
        dataScopeService.assertCandidate(sourceId);
        dataScopeService.assertCandidate(request.targetCandidateId());
        if (request.targetCandidateId() == null || request.targetCandidateId().equals(sourceId)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "合并目标不能为空且不能与源候选人相同");
        }
        Candidate source = candidateMapper.selectById(sourceId);
        Candidate target = candidateMapper.selectById(request.targetCandidateId());
        if (source == null || target == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "候选人不存在");
        }
        List<Resume> moved = resumeMapper.selectList(new LambdaQueryWrapper<Resume>()
                .eq(Resume::getCandidateId, sourceId));
        for (Resume resume : moved) {
            resume.setCandidateId(target.getId());
            resume.setIsCurrent("0");
            resumeMapper.updateById(resume);
        }
        matchMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<com.recruit.domain.entity.MatchRecord>()
                .eq(com.recruit.domain.entity.MatchRecord::getCandidateId, sourceId)
                .set(com.recruit.domain.entity.MatchRecord::getCandidateId, target.getId()));
        source.setMergedToId(target.getId());
        source.setStatus("MERGED");
        candidateMapper.updateById(source);
        ensureCurrentResume(target.getId());
        auditService.record("CANDIDATE", "MERGE", "CANDIDATE", String.valueOf(sourceId), "SUCCESS",
                java.util.Map.of("target", target.getId(), "reason", str(request.reason()),
                        "movedResumes", moved.size()), null);
        return new CandidateDtos.SummaryVO(target.getId(), target.getName(), moved.size());
    }

    /**
     * 拆分错误合并的候选人：把指定简历版本（及其匹配记录）迁到新建候选人。
     */
    @Transactional
    public CandidateDtos.SummaryVO splitCandidate(Long candidateId, ResumeDtos.CandidateSplitRequest request) {
        dataScopeService.assertCandidate(candidateId);
        Candidate source = candidateMapper.selectById(candidateId);
        if (source == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "候选人不存在");
        }
        List<Long> resumeIds = request.resumeIds() == null ? List.of() : request.resumeIds();
        if (resumeIds.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请选择要拆分的简历版本");
        }
        List<Resume> resumes = resumeMapper.selectList(new LambdaQueryWrapper<Resume>()
                .in(Resume::getId, resumeIds).eq(Resume::getCandidateId, candidateId));
        if (resumes.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "所选简历不属于该候选人");
        }
        Candidate created = new Candidate();
        created.setName(StringUtils.hasText(request.name()) ? request.name() : str(source.getName()));
        created.setResumeSource(source.getResumeSource());
        created.setStatus("NEW");
        created.setOwnerUserId(source.getOwnerUserId());
        created.setDeptId(source.getDeptId());
        candidateMapper.insert(created);
        for (Resume resume : resumes) {
            resume.setCandidateId(created.getId());
            resume.setIsCurrent("0");
            resumeMapper.updateById(resume);
        }
        matchMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<com.recruit.domain.entity.MatchRecord>()
                .in(com.recruit.domain.entity.MatchRecord::getResumeId, resumeIds)
                .set(com.recruit.domain.entity.MatchRecord::getCandidateId, created.getId()));
        ensureCurrentResume(created.getId());
        ensureCurrentResume(source.getId());
        auditService.record("CANDIDATE", "SPLIT", "CANDIDATE", String.valueOf(candidateId), "SUCCESS",
                java.util.Map.of("newCandidateId", created.getId(), "resumeIds", resumeIds), null);
        return new CandidateDtos.SummaryVO(created.getId(), created.getName(), resumes.size());
    }

    public void markParsing(Long mailId) {
        MailMessage mail = mailMessageMapper.selectById(mailId);
        if (mail != null) {
            mail.setClassifyStatus(MailStatus.PARSING.name());
            mailMessageMapper.updateById(mail);
        }
    }

    private Resume saveResume(Candidate candidate, MailMessage mail, Long attachmentId, String fileHash,
                              ResumeRuleParser.ParsedResume parsed, String model, String promptVersion) {
        resumeMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Resume>()
                .eq(Resume::getCandidateId, candidate.getId())
                .eq(Resume::getIsCurrent, "1")
                .set(Resume::getIsCurrent, "0")
                .set(Resume::getParseStatus, ResumeStatus.SUPERSEDED.name()));

        int version = resumeMapper.selectCount(new LambdaQueryWrapper<Resume>()
                .eq(Resume::getCandidateId, candidate.getId())).intValue() + 1;

        Resume resume = new Resume();
        resume.setCandidateId(candidate.getId());
        resume.setMailId(mail.getId());
        resume.setAttachmentId(attachmentId);
        resume.setSourceType(attachmentId == null ? "MAIL_BODY" : "MAIL_ATTACHMENT");
        resume.setVersionNo(version);
        resume.setIsCurrent("1");
        resume.setParseStatus(ResumeStatus.SUCCESS.name());
        resume.setName(parsed.name);
        if (StringUtils.hasText(parsed.phone)) {
            resume.setPhoneEnc(aesCipher.encrypt(parsed.phone));
            resume.setPhoneMask(MaskUtil.maskPhone(parsed.phone));
        }
        if (StringUtils.hasText(parsed.email)) {
            resume.setEmailEnc(aesCipher.encrypt(parsed.email));
            resume.setEmailMask(MaskUtil.maskEmail(parsed.email));
        }
        resume.setCity(parsed.city);
        resume.setJobIntention(parsed.jobIntention);
        resume.setSkillTags(JsonUtil.safeJson(parsed.skills));
        resume.setEducationJson(parsed.degree == null ? "[]" : JsonUtil.safeJson(List.of(Map.of(
                "degree", parsed.degree, "school", parsed.school == null ? "" : parsed.school))));
        resume.setWorkJson(parsed.currentCompany == null ? "[]" : JsonUtil.safeJson(List.of(Map.of(
                "company", parsed.currentCompany, "current", true))));
        resume.setProjectJson("[]");
        resume.setConfidenceJson(JsonUtil.safeJson(ResumeRuleParser.confidence(parsed)));
        resume.setEvidenceJson(ResumeRuleParser.evidence(parsed.rawText, "skills"));
        resume.setRawText(truncate(parsed.rawText, 20000));
        resume.setTextHash(MaskUtil.sha256(parsed.rawText));
        resume.setFileHash(fileHash);
        resume.setModelName(model);
        resume.setPromptVersion(promptVersion);
        resume.setParseTime(LocalDateTime.now());
        resumeMapper.insert(resume);
        return resume;
    }

    private Long resolveOwnerDept(Long ownerUserId) {
        Long currentDept = com.recruit.common.security.SecurityUtils.deptId();
        if (currentDept != null || ownerUserId == null) {
            return currentDept;
        }
        com.recruit.domain.entity.User owner = userMapper.selectById(ownerUserId);
        return owner == null ? null : owner.getDeptId();
    }

    private Candidate upsertCandidate(ResumeRuleParser.ParsedResume parsed, MailMessage mail, Long ownerUserId) {
        Candidate candidate = null;
        if (StringUtils.hasText(parsed.phone)) {
            candidate = candidateMapper.selectOne(new LambdaQueryWrapper<Candidate>()
                    .eq(Candidate::getPhoneHash, MaskUtil.sha256(parsed.phone)).last("LIMIT 1"));
        }
        if (candidate == null && StringUtils.hasText(parsed.email)) {
            candidate = candidateMapper.selectOne(new LambdaQueryWrapper<Candidate>()
                    .eq(Candidate::getEmailHash, MaskUtil.sha256(parsed.email)).last("LIMIT 1"));
        }
        if (candidate == null) {
            candidate = new Candidate();
            candidate.setName(StringUtils.hasText(parsed.name) ? parsed.name : "未知候选人");
            candidate.setResumeSource("MAIL");
            candidate.setStatus("NEW");
            candidate.setOwnerUserId(ownerUserId);
            candidate.setDeptId(resolveOwnerDept(ownerUserId));
            candidate.setSkillTags(JsonUtil.safeJson(parsed.skills));
            candidate.setYearsOfExperience(parsed.years == null ? null : BigDecimal.valueOf(parsed.years));
            candidate.setHighestDegree(parsed.degree);
            candidate.setSchool(parsed.school);
            candidate.setCity(parsed.city);
            candidate.setCurrentCompany(parsed.currentCompany);
            candidate.setJobIntention(parsed.jobIntention);
            candidate.setDedupeKey(MaskUtil.sha256((parsed.name == null ? "" : parsed.name)
                    + (parsed.phone == null ? "" : parsed.phone) + (parsed.email == null ? "" : parsed.email)));
            fillCandidateSensitive(candidate, parsed);
            candidateMapper.insert(candidate);
        } else {
            if (candidate.getYearsOfExperience() == null && parsed.years != null) {
                candidate.setYearsOfExperience(BigDecimal.valueOf(parsed.years));
            }
            if (candidate.getHighestDegree() == null) {
                candidate.setHighestDegree(parsed.degree);
            }
            fillCandidateSensitive(candidate, parsed);
            candidateMapper.updateById(candidate);
        }
        return candidate;
    }

    private void fillCandidateSensitive(Candidate candidate, ResumeRuleParser.ParsedResume parsed) {
        if (StringUtils.hasText(parsed.phone) && candidate.getPhoneHash() == null) {
            candidate.setPhoneEnc(aesCipher.encrypt(parsed.phone));
            candidate.setPhoneMask(MaskUtil.maskPhone(parsed.phone));
            candidate.setPhoneHash(MaskUtil.sha256(parsed.phone));
        }
        if (StringUtils.hasText(parsed.email) && candidate.getEmailHash() == null) {
            candidate.setEmailEnc(aesCipher.encrypt(parsed.email));
            candidate.setEmailMask(MaskUtil.maskEmail(parsed.email));
            candidate.setEmailHash(MaskUtil.sha256(parsed.email));
        }
    }

    private void updateMail(MailMessage mail, MailStatus status, Long candidateId, String error) {
        mail.setClassifyStatus(status.name());
        if (candidateId != null) {
            mail.setCandidateId(candidateId);
        }
        mail.setParseError(error);
        mailMessageMapper.updateById(mail);
    }

    @SuppressWarnings("unchecked")
    private void mergeLlm(ResumeRuleParser.ParsedResume parsed, String json) {
        Map<String, Object> result = JsonUtil.toMap(json);
        if (result.isEmpty()) {
            return;
        }
        parsed.name = string(result, "name", parsed.name);
        parsed.phone = string(result, "phone", parsed.phone);
        parsed.email = string(result, "email", parsed.email);
        parsed.city = string(result, "city", parsed.city);
        parsed.jobIntention = string(result, "jobIntention", parsed.jobIntention);
        Object skills = result.get("skills");
        if (skills instanceof List<?> list) {
            parsed.skills = list.stream().map(String::valueOf).toList();
        }
        Object years = result.get("yearsOfExperience");
        if (years instanceof Number number) {
            parsed.years = number.doubleValue();
        }
    }

    private String string(Map<String, Object> map, String key, String fallback) {
        Object value = map.get(key);
        return value instanceof String s && !s.isBlank() ? s : fallback;
    }

    private Optional<PromptTemplate> activePrompt(String scene) {
        return Optional.ofNullable(promptTemplateMapper.selectOne(new LambdaQueryWrapper<PromptTemplate>()
                .eq(PromptTemplate::getScene, scene)
                .eq(PromptTemplate::getStatus, "ACTIVE")
                .orderByDesc(PromptTemplate::getId)
                .last("LIMIT 1")));
    }

    private List<String> parseSkills(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            List<Object> raw = JsonUtil.mapper().readValue(json,
                    new com.fasterxml.jackson.core.type.TypeReference<List<Object>>() {
                    });
            List<String> result = new ArrayList<>();
            for (Object item : raw) {
                if (item instanceof Map<?, ?> map) {
                    Object name = map.get("name");
                    if (name != null) {
                        result.add(String.valueOf(name));
                    }
                } else if (item != null) {
                    result.add(String.valueOf(item));
                }
            }
            return result;
        } catch (Exception e) {
            return List.of();
        }
    }

    private BigDecimal confidenceAvg(Resume resume) {
        Map<String, Object> map = JsonUtil.toMap(resume.getConfidenceJson());
        if (map.isEmpty()) {
            return null;
        }
        double sum = 0;
        int count = 0;
        for (Object value : map.values()) {
            if (value instanceof Number number) {
                sum += number.doubleValue();
                count++;
            }
        }
        return count == 0 ? null : BigDecimal.valueOf(sum / count).setScale(3, java.math.RoundingMode.HALF_UP);
    }

    private Resume requireResume(Long resumeId) {
        Resume resume = resumeMapper.selectById(resumeId);
        if (resume == null) {
            throw new BizException(ErrorCode.RECRUIT_RESUME_NOT_FOUND);
        }
        dataScopeService.assertCandidate(resume.getCandidateId());
        return resume;
    }

    private byte[] safeRead(String path) {
        try {
            return path == null ? null : storageService.read(path);
        } catch (Exception e) {
            log.warn("读取附件失败 {}: {}", path, e.getMessage());
            return null;
        }
    }

    private Candidate findCandidate(String phone, String email) {
        Candidate candidate = null;
        if (StringUtils.hasText(phone)) {
            candidate = candidateMapper.selectOne(new LambdaQueryWrapper<Candidate>()
                    .eq(Candidate::getPhoneHash, MaskUtil.sha256(phone)).last("LIMIT 1"));
        }
        if (candidate == null && StringUtils.hasText(email)) {
            candidate = candidateMapper.selectOne(new LambdaQueryWrapper<Candidate>()
                    .eq(Candidate::getEmailHash, MaskUtil.sha256(email)).last("LIMIT 1"));
        }
        return candidate;
    }

    private void fillSensitive(Candidate candidate, String phone, String email) {
        if (StringUtils.hasText(phone)) {
            candidate.setPhoneEnc(aesCipher.encrypt(phone));
            candidate.setPhoneMask(MaskUtil.maskPhone(phone));
            candidate.setPhoneHash(MaskUtil.sha256(phone));
        }
        if (StringUtils.hasText(email)) {
            candidate.setEmailEnc(aesCipher.encrypt(email));
            candidate.setEmailMask(MaskUtil.maskEmail(email));
            candidate.setEmailHash(MaskUtil.sha256(email));
        }
    }

    private void fillResumeSensitive(Resume resume, String phone, String email) {
        if (StringUtils.hasText(phone)) {
            resume.setPhoneEnc(aesCipher.encrypt(phone));
            resume.setPhoneMask(MaskUtil.maskPhone(phone));
        }
        if (StringUtils.hasText(email)) {
            resume.setEmailEnc(aesCipher.encrypt(email));
            resume.setEmailMask(MaskUtil.maskEmail(email));
        }
    }

    private void supersedeCurrent(Long candidateId) {
        resumeMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Resume>()
                .eq(Resume::getCandidateId, candidateId)
                .eq(Resume::getIsCurrent, "1")
                .set(Resume::getIsCurrent, "0")
                .set(Resume::getParseStatus, ResumeStatus.SUPERSEDED.name()));
    }

    private void ensureCurrentResume(Long candidateId) {
        Long current = resumeMapper.selectCount(new LambdaQueryWrapper<Resume>()
                .eq(Resume::getCandidateId, candidateId)
                .eq(Resume::getIsCurrent, "1"));
        if (current != null && current > 0) {
            return;
        }
        Resume latest = resumeMapper.selectOne(new LambdaQueryWrapper<Resume>()
                .eq(Resume::getCandidateId, candidateId)
                .orderByDesc(Resume::getId)
                .last("LIMIT 1"));
        if (latest != null && !ResumeStatus.SUPERSEDED.name().equals(latest.getParseStatus())) {
            latest.setIsCurrent("1");
            resumeMapper.updateById(latest);
        }
    }

    private String str(String value) {
        return value == null ? "" : value;
    }

    private boolean isImage(MailAttachment attachment) {
        if (attachment == null) {
            return false;
        }
        String mime = attachment.getMimeType() == null ? "" : attachment.getMimeType().toLowerCase();
        if (mime.startsWith("image/")) {
            return true;
        }
        String name = attachment.getFileName() == null ? "" : attachment.getFileName().toLowerCase();
        return name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg")
                || name.endsWith(".bmp") || name.endsWith(".gif") || name.endsWith(".webp");
    }

    private String truncate(String text, int max) {
        return text == null || text.length() <= max ? text : text.substring(0, max);
    }
}
