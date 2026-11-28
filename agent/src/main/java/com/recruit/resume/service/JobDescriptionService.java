package com.recruit.resume.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.PageResult;
import com.recruit.resume.dto.JobSaveRequest;
import com.recruit.resume.dto.JobVO;
import com.recruit.resume.entity.JobDescription;
import com.recruit.resume.entity.MatchResult;
import com.recruit.resume.mapper.JobDescriptionMapper;
import com.recruit.resume.mapper.MatchResultMapper;
import com.recruit.resume.support.DocumentTextExtractor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * 招聘 JD 管理服务。
 * <p>
 * 能力：新增 / 修改 / 删除 / 详情 / 关键词分页搜索 / 文件抽取文本。
 * 权限：所有操作都按当前登录用户隔离，非本人 JD 一律 403。
 */
@Service
public class JobDescriptionService {

    private static final Logger log = LoggerFactory.getLogger(JobDescriptionService.class);

    private static final String SOURCE_TEXT = "TEXT";
    private static final String SOURCE_FILE = "FILE";
    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 100;

    private final JobDescriptionMapper mapper;
    private final MatchResultMapper matchResultMapper;
    private final DocumentTextExtractor textExtractor;

    public JobDescriptionService(JobDescriptionMapper mapper,
                                 MatchResultMapper matchResultMapper,
                                 DocumentTextExtractor textExtractor) {
        this.mapper = mapper;
        this.matchResultMapper = matchResultMapper;
        this.textExtractor = textExtractor;
    }

    /** 新增 JD */
    public JobVO create(JobSaveRequest request) {
        Long userId = currentUserId();
        validate(request);
        LocalDateTime now = LocalDateTime.now();

        JobDescription jd = new JobDescription();
        jd.setUserId(userId);
        apply(jd, request);
        jd.setCreateTime(now);
        jd.setUpdateTime(now);
        try {
            mapper.insert(jd);
        } catch (DataAccessException e) {
            log.error("新增 JD 失败 userId={}", userId, e);
            throw new BusinessException("JD 保存失败，请稍后重试");
        }
        return JobVO.from(jd);
    }

    /** 修改 JD（全量覆盖可编辑字段） */
    public JobVO update(Long id, JobSaveRequest request) {
        Long userId = currentUserId();
        validate(request);
        JobDescription jd = requireOwned(id, userId);
        apply(jd, request);
        jd.setUpdateTime(LocalDateTime.now());
        try {
            mapper.updateById(jd);
        } catch (DataAccessException e) {
            log.error("修改 JD 失败 id={}, userId={}", id, userId, e);
            throw new BusinessException("JD 更新失败，请稍后重试");
        }
        return JobVO.from(jd);
    }

    /** 删除 JD（同时清理关联匹配结果） */
    public void delete(Long id) {
        Long userId = currentUserId();
        requireOwned(id, userId);
        try {
            // 级联清理该 JD 的匹配结果，避免列表页出现指向已删除 JD 的孤儿记录
            matchResultMapper.delete(new QueryWrapper<MatchResult>()
                    .eq("user_id", userId)
                    .eq("jd_id", id));
            mapper.deleteById(id);
        } catch (DataAccessException e) {
            log.error("删除 JD 失败 id={}, userId={}", id, userId, e);
            throw new BusinessException("JD 删除失败，请稍后重试");
        }
    }

    /** JD 详情 */
    public JobVO detail(Long id) {
        return JobVO.from(requireOwned(id, currentUserId()));
    }

    /** 关键词分页搜索：岗位名称 / 关键词 / 职责 / 要求 */
    public PageResult<JobVO> list(String keyword, int page, int size) {
        Long userId = currentUserId();
        int pageNo = Math.max(page, 1);
        int pageSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);

        QueryWrapper<JobDescription> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId);
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like("title", kw)
                    .or().like("keywords", kw)
                    .or().like("responsibilities", kw)
                    .or().like("requirements", kw));
        }
        wrapper.orderByDesc("update_time").orderByDesc("id");

        try {
            Page<JobDescription> result = mapper.selectPage(new Page<>(pageNo, pageSize), wrapper);
            List<JobVO> records = result.getRecords().stream()
                    .map(JobVO::from)
                    .collect(Collectors.toList());
            return new PageResult<>(pageNo, pageSize, result.getTotal(), records);
        } catch (DataAccessException e) {
            log.error("查询 JD 列表失败 userId={}", userId, e);
            throw new BusinessException("JD 查询失败，请稍后重试");
        }
    }

    /**
     * 从 PDF / Word 文件抽取 JD 文本，供前端填充到表单。
     * 只抽取文本，不落库；用户确认后再调用新增接口。
     */
    public String extractText(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请选择要上传的文件");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        String ext = ResumeFileStorage.extensionOf(name);
        if (!List.of("pdf", "doc", "docx", "txt").contains(ext.toLowerCase(Locale.ROOT))) {
            throw new BusinessException("JD 文件仅支持 pdf / doc / docx / txt");
        }
        try {
            return textExtractor.extract(ext, file.getBytes()).trim();
        } catch (IOException e) {
            throw new BusinessException("文件读取失败，请重新上传");
        } catch (DocumentTextExtractor.DocumentExtractException e) {
            throw new BusinessException(e.getMessage());
        }
    }

    // ==================== 私有辅助 ====================

    private void validate(JobSaveRequest request) {
        if (request == null || request.getTitle() == null || request.getTitle().isBlank()) {
            throw new BusinessException("岗位名称不能为空");
        }
    }

    /** 把请求字段写入实体（sourceType 收敛为 TEXT/FILE） */
    private void apply(JobDescription jd, JobSaveRequest request) {
        jd.setTitle(request.getTitle().trim());
        jd.setDepartment(trimToNull(request.getDepartment()));
        jd.setSalaryRange(trimToNull(request.getSalaryRange()));
        jd.setResponsibilities(trimToNull(request.getResponsibilities()));
        jd.setRequirements(trimToNull(request.getRequirements()));
        jd.setKeywords(trimToNull(request.getKeywords()));
        jd.setRawContent(trimToNull(request.getRawContent()));
        String source = request.getSourceType() == null ? SOURCE_TEXT : request.getSourceType().toUpperCase(Locale.ROOT);
        jd.setSourceType(SOURCE_FILE.equals(source) ? SOURCE_FILE : SOURCE_TEXT);
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private Long currentUserId() {
        Long userId = CurrentUserHolder.getUserId();
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        return userId;
    }

    private JobDescription requireOwned(Long id, Long userId) {
        if (id == null) {
            throw new BusinessException("JD id 不能为空");
        }
        JobDescription jd;
        try {
            jd = mapper.selectById(id);
        } catch (DataAccessException e) {
            log.error("查询 JD 失败 id={}", id, e);
            throw new BusinessException("JD 查询失败，请稍后重试");
        }
        if (jd == null) {
            throw new BusinessException("JD 不存在");
        }
        if (!userId.equals(jd.getUserId())) {
            throw new BusinessException(403, "无权访问该 JD");
        }
        return jd;
    }
}
