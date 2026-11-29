package com.recruit.resume.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.PageResult;
import com.recruit.resume.dto.BatchUploadResult;
import com.recruit.resume.dto.ResumeUpdateRequest;
import com.recruit.resume.dto.ResumeVO;
import com.recruit.resume.entity.MatchResult;
import com.recruit.resume.entity.Resume;
import com.recruit.resume.mapper.MatchResultMapper;
import com.recruit.resume.mapper.ResumeMapper;
import com.recruit.resume.support.DocumentTextExtractor;
import com.recruit.resume.support.ResumeRuleParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 简历服务：批量上传、文本抽取、规则解析、人工修正、搜索、删除、重解析。
 * <p>
 * 处理链路：
 * <pre>
 * PDF/Word → DocumentTextExtractor → 纯文本 → ResumeRuleParser → 结构化字段
 * 图片     → 多模态 LLM 识别 → 纯文本 → ResumeRuleParser → 结构化字段
 * </pre>
 * 解析失败不会丢弃简历：记录 parse_status=FAILED 与失败原因，用户可人工补齐字段后继续匹配。
 * 所有数据按当前用户隔离，非本人简历访问一律 403。
 */
@Service
public class ResumeService {

    private static final Logger log = LoggerFactory.getLogger(ResumeService.class);

    private static final Set<String> IMAGE_EXTENSIONS = Set.of("jpg", "jpeg", "png");
    private static final Set<String> ALLOWED_STATUS =
            Set.of(Resume.STATUS_PENDING, Resume.STATUS_PARSING, Resume.STATUS_SUCCESS, Resume.STATUS_FAILED);
    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_ERROR_LENGTH = 500;

    private final ResumeMapper resumeMapper;
    private final MatchResultMapper matchResultMapper;
    private final ResumeFileStorage storage;
    private final DocumentTextExtractor textExtractor;
    private final ResumeRuleParser ruleParser;
    private final ResumeImageRecognizer imageRecognizer;

    public ResumeService(ResumeMapper resumeMapper,
                         MatchResultMapper matchResultMapper,
                         ResumeFileStorage storage,
                         DocumentTextExtractor textExtractor,
                         ResumeRuleParser ruleParser,
                         ResumeImageRecognizer imageRecognizer) {
        this.resumeMapper = resumeMapper;
        this.matchResultMapper = matchResultMapper;
        this.storage = storage;
        this.textExtractor = textExtractor;
        this.ruleParser = ruleParser;
        this.imageRecognizer = imageRecognizer;
    }

    /**
     * 批量上传简历：逐个文件独立处理，单个失败不影响其他文件。
     */
    public BatchUploadResult upload(MultipartFile[] files) {
        Long userId = currentUserId();
        if (files == null || files.length == 0) {
            throw new BusinessException("请选择要上传的简历文件");
        }
        BatchUploadResult result = new BatchUploadResult();
        for (MultipartFile file : files) {
            String name = file.getOriginalFilename() == null ? "未命名文件" : file.getOriginalFilename();
            try {
                result.addItem(uploadOne(userId, file));
            } catch (BusinessException e) {
                result.addError(name + "：" + e.getMessage());
            } catch (RuntimeException e) {
                log.error("简历上传失败 userId={}, file={}", userId, name, e);
                result.addError(name + "：处理失败，请稍后重试");
            }
        }
        return result;
    }

    /** 上传并解析单个简历 */
    private ResumeVO uploadOne(Long userId, MultipartFile file) {
        return ResumeVO.from(createAndParse(userId, storage.store(userId, file), null), false);
    }

    /**
     * 邮件附件导入简历（系统内部调用）。
     * <p>
     * 与手动上传共用落盘、解析与失败降级逻辑；区别是显式传入归属用户（邮件接收人），
     * 并记录 {@code sourceMailId}，配合 (user_id, source_mail_id) 唯一索引保证同一封邮件只导入一次。
     * 解析失败不抛出异常，简历保留为 FAILED 状态，允许用户后续人工补齐。
     */
    public Resume importFromEmail(Long userId, String fileName, byte[] content, Long sourceMailId) {
        if (userId == null) {
            throw new BusinessException("邮件归属用户为空");
        }
        if (sourceMailId == null) {
            throw new BusinessException("来源邮件 id 为空");
        }
        return createAndParse(userId, storage.store(userId, fileName, content), sourceMailId);
    }

    /** 落盘 + 建记录 + 解析（上传与邮件导入共用） */
    private Resume createAndParse(Long userId, ResumeFileStorage.StoredFile stored, Long sourceMailId) {
        LocalDateTime now = LocalDateTime.now();

        Resume resume = new Resume();
        resume.setUserId(userId);
        resume.setSourceMailId(sourceMailId);
        // 来源标记：有来源邮件即邮件附件入库，否则视为手动上传（V17 新增列）
        resume.setSource(sourceMailId == null ? Resume.SOURCE_UPLOAD : Resume.SOURCE_MAIL);
        resume.setFileName(stored.originalName());
        resume.setFileType(stored.extension());
        resume.setFilePath(stored.relativePath());
        resume.setFileSize(stored.size());
        resume.setParseStatus(Resume.STATUS_PARSING);
        resume.setCreateTime(now);
        resume.setUpdateTime(now);
        try {
            resumeMapper.insert(resume);
        } catch (DataAccessException e) {
            // 落库失败时清理已保存的文件，避免产生孤儿文件
            storage.deleteQuietly(stored.relativePath());
            log.error("简历落库失败 userId={}, file={}", userId, stored.originalName(), e);
            throw new BusinessException("简历保存失败，请稍后重试");
        }

        try {
            String text = extractText(stored);
            fillParsedFields(resume, text);
            resume.setParseStatus(Resume.STATUS_SUCCESS);
            resume.setParseError(null);
        } catch (BusinessException e) {
            resume.setParseStatus(Resume.STATUS_FAILED);
            resume.setParseError(truncate(e.getMessage()));
        } catch (RuntimeException e) {
            log.warn("简历解析失败 id={}, file={}: {}", resume.getId(), stored.originalName(), e.getMessage());
            resume.setParseStatus(Resume.STATUS_FAILED);
            resume.setParseError(truncate("简历解析失败：" + e.getMessage()));
        }
        resume.setUpdateTime(LocalDateTime.now());
        resumeMapper.updateById(resume);
        return resume;
    }

    /** 按扩展名选择抽取方式：图片走多模态模型，其余走文档文本抽取 */
    private String extractText(ResumeFileStorage.StoredFile stored) {
        byte[] bytes = storage.read(stored.relativePath());
        if (IMAGE_EXTENSIONS.contains(stored.extension())) {
            return imageRecognizer.recognize(bytes, ResumeFileStorage.imageMimeType(stored.extension()));
        }
        return textExtractor.extract(stored.extension(), bytes);
    }

    /** 把纯文本交给规则解析器，并写入实体字段 */
    private void fillParsedFields(Resume resume, String text) {
        if (text == null || text.isBlank()) {
            throw new BusinessException("未从简历中提取到文本内容");
        }
        resume.setRawText(text);
        ResumeRuleParser.ParsedResume parsed = ruleParser.parse(text);
        resume.setName(parsed.getName());
        resume.setPhone(parsed.getPhone());
        resume.setEmail(parsed.getEmail());
        resume.setWorkYears(parsed.getWorkYears());
        resume.setEducation(parsed.getEducation());
        resume.setSchool(parsed.getSchool());
        resume.setMajor(parsed.getMajor());
        resume.setWorkExperience(parsed.getWorkExperience());
        resume.setSkills(parsed.getSkills().isEmpty() ? null : String.join(",", parsed.getSkills()));
    }

    /** 重新解析已上传的简历（文件丢失时提示重新上传） */
    public ResumeVO reparse(Long id) {
        Long userId = currentUserId();
        Resume resume = requireOwned(id, userId);
        if (resume.getFilePath() == null || resume.getFilePath().isBlank()) {
            throw new BusinessException("原始文件不存在，请重新上传");
        }
        byte[] bytes = storage.read(resume.getFilePath());
        try {
            if (IMAGE_EXTENSIONS.contains(resume.getFileType())) {
                fillParsedFields(resume, imageRecognizer.recognize(bytes, ResumeFileStorage.imageMimeType(resume.getFileType())));
            } else {
                fillParsedFields(resume, textExtractor.extract(resume.getFileType(), bytes));
            }
        } catch (DocumentTextExtractor.DocumentExtractException e) {
            throw new BusinessException(e.getMessage());
        }
        resume.setParseStatus(Resume.STATUS_SUCCESS);
        resume.setParseError(null);
        resume.setUpdateTime(LocalDateTime.now());
        resumeMapper.updateById(resume);
        return ResumeVO.from(resume, true);
    }

    /** 人工修正结构化字段：只覆盖非 null 字段 */
    public ResumeVO update(Long id, ResumeUpdateRequest request) {
        Long userId = currentUserId();
        if (request == null) {
            throw new BusinessException("请求内容不能为空");
        }
        Resume resume = requireOwned(id, userId);
        boolean changed = false;
        if (request.getName() != null) { resume.setName(trimToNull(request.getName())); changed = true; }
        if (request.getPhone() != null) { resume.setPhone(trimToNull(request.getPhone())); changed = true; }
        if (request.getEmail() != null) { resume.setEmail(trimToNull(request.getEmail())); changed = true; }
        if (request.getWorkYears() != null) { resume.setWorkYears(request.getWorkYears()); changed = true; }
        if (request.getEducation() != null) { resume.setEducation(trimToNull(request.getEducation())); changed = true; }
        if (request.getSchool() != null) { resume.setSchool(trimToNull(request.getSchool())); changed = true; }
        if (request.getMajor() != null) { resume.setMajor(trimToNull(request.getMajor())); changed = true; }
        if (request.getWorkExperience() != null) { resume.setWorkExperience(trimToNull(request.getWorkExperience())); changed = true; }
        if (request.getSkills() != null) { resume.setSkills(trimToNull(request.getSkills())); changed = true; }
        if (request.getRawText() != null) { resume.setRawText(trimToNull(request.getRawText())); changed = true; }

        if (!changed) {
            throw new BusinessException("请至少修改一个字段");
        }
        // 解析失败的简历被人工补齐后视为可用，避免状态一直停留在 FAILED
        if (Resume.STATUS_FAILED.equals(resume.getParseStatus())) {
            resume.setParseStatus(Resume.STATUS_SUCCESS);
            resume.setParseError(null);
        }
        resume.setUpdateTime(LocalDateTime.now());
        try {
            resumeMapper.updateById(resume);
        } catch (DataAccessException e) {
            log.error("更新简历失败 id={}, userId={}", id, userId, e);
            throw new BusinessException("简历更新失败，请稍后重试");
        }
        return ResumeVO.from(resume, true);
    }

    /** 关键词分页搜索：姓名 / 手机 / 邮箱 / 技能 / 文件名 */
    public PageResult<ResumeVO> list(String keyword, String parseStatus, int page, int size) {
        Long userId = currentUserId();
        int pageNo = Math.max(page, 1);
        int pageSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);

        QueryWrapper<Resume> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId);
        if (parseStatus != null && !parseStatus.isBlank()) {
            String status = parseStatus.trim().toUpperCase(Locale.ROOT);
            if (!ALLOWED_STATUS.contains(status)) {
                throw new BusinessException("非法的解析状态：" + parseStatus);
            }
            wrapper.eq("parse_status", status);
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like("name", kw)
                    .or().like("phone", kw)
                    .or().like("email", kw)
                    .or().like("skills", kw)
                    .or().like("file_name", kw));
        }
        wrapper.orderByDesc("create_time").orderByDesc("id");

        try {
            Page<Resume> result = resumeMapper.selectPage(new Page<>(pageNo, pageSize), wrapper);
            List<ResumeVO> records = result.getRecords().stream()
                    .map(r -> ResumeVO.from(r, false))
                    .collect(Collectors.toList());
            return new PageResult<>(pageNo, pageSize, result.getTotal(), records);
        } catch (DataAccessException e) {
            log.error("查询简历列表失败 userId={}", userId, e);
            throw new BusinessException("简历查询失败，请稍后重试");
        }
    }

    /** 简历详情（含原文） */
    public ResumeVO detail(Long id) {
        return ResumeVO.from(requireOwned(id, currentUserId()), true);
    }

    /** 删除简历：同时清理匹配结果与落盘文件 */
    public void delete(Long id) {
        Long userId = currentUserId();
        Resume resume = requireOwned(id, userId);
        try {
            matchResultMapper.delete(new QueryWrapper<MatchResult>()
                    .eq("user_id", userId)
                    .eq("resume_id", id));
            resumeMapper.deleteById(id);
            storage.deleteQuietly(resume.getFilePath());
        } catch (DataAccessException e) {
            log.error("删除简历失败 id={}, userId={}", id, userId, e);
            throw new BusinessException("简历删除失败，请稍后重试");
        }
    }

    // ==================== 私有辅助 ====================

    private Long currentUserId() {
        Long userId = CurrentUserHolder.getUserId();
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        return userId;
    }

    private Resume requireOwned(Long id, Long userId) {
        if (id == null) {
            throw new BusinessException("简历 id 不能为空");
        }
        Resume resume;
        try {
            resume = resumeMapper.selectById(id);
        } catch (DataAccessException e) {
            log.error("查询简历失败 id={}", id, e);
            throw new BusinessException("简历查询失败，请稍后重试");
        }
        if (resume == null) {
            throw new BusinessException("简历不存在");
        }
        if (!userId.equals(resume.getUserId())) {
            throw new BusinessException(403, "无权访问该简历");
        }
        return resume;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String truncate(String message) {
        if (message == null) {
            return null;
        }
        return message.length() <= MAX_ERROR_LENGTH ? message : message.substring(0, MAX_ERROR_LENGTH);
    }
}
