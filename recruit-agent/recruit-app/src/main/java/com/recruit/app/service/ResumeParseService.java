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
    private final PromptTemplateMapper promptTemplateMapper;
    private final StorageService storageService;
    private final DocumentTextExtractor textExtractor;
    private final LlmClient llmClient;
    private final AesCipher aesCipher;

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
        if (primary != null) {
            byte[] content = safeRead(primary.getStoragePath());
            if (content != null) {
                text = textExtractor.extract(content, primary.getFileName());
                attachmentId = primary.getId();
                fileHash = primary.getSha256();
            }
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
        Page<Resume> page = resumeMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        List<ResumeDtos.ResumeVO> rows = page.getRecords().stream().map(resume -> {
            Candidate candidate = candidateMapper.selectById(resume.getCandidateId());
            return new ResumeDtos.ResumeVO(resume.getId(), resume.getCandidateId(),
                    resume.getName(), resume.getCity(), resume.getJobIntention(),
                    candidate == null ? null : candidate.getYearsOfExperience(),
                    candidate == null ? null : candidate.getHighestDegree(),
                    candidate == null ? null : candidate.getSchool(),
                    parseSkills(resume.getSkillTags()),
                    resume.getParseStatus(), confidenceAvg(resume), resume.getSourceType(),
                    resume.getCreateTime(), resume.getMailId());
        }).toList();
        return PageResult.of(rows, page.getTotal(), pageNum, pageSize);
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

    private String truncate(String text, int max) {
        return text == null || text.length() <= max ? text : text.substring(0, max);
    }
}
