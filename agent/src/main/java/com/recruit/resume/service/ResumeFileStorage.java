package com.recruit.resume.service;

import com.recruit.common.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 简历文件存储：按用户分目录落盘，数据库只保存相对路径。
 * <p>
 * 目录结构：{upload-dir}/resume/{userId}/{uuid}.{ext}
 * <p>
 * 安全约束：
 * <ul>
 *   <li>只允许 pdf / doc / docx / jpg / jpeg / png；</li>
 *   <li>原始文件名只用于展示，落盘名用 UUID，避免路径穿越与重名覆盖；</li>
 *   <li>读取/删除时对相对路径做归一化，防止越出上传根目录。</li>
 * </ul>
 */
@Component
public class ResumeFileStorage {

    private static final Logger log = LoggerFactory.getLogger(ResumeFileStorage.class);

    /** 允许的扩展名 */
    private static final Set<String> ALLOWED_EXTENSIONS =
            Set.of("pdf", "doc", "docx", "jpg", "jpeg", "png");

    private final Path baseDir;

    public ResumeFileStorage(@Value("${recruit.upload-dir:./uploads}") String uploadDir) {
        this.baseDir = Paths.get(uploadDir).toAbsolutePath().normalize();
    }

    /**
     * 保存上传文件。
     *
     * @return 相对路径（如 resume/1/xxx.pdf）与扩展名
     */
    public StoredFile store(Long userId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("上传文件不能为空");
        }
        String original = file.getOriginalFilename() == null ? "unknown" : file.getOriginalFilename();
        // 只取文件名部分，杜绝 "..\\..\\x" 之类的路径穿越
        original = Paths.get(original).getFileName().toString();
        String ext = extensionOf(original);
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            throw new BusinessException("不支持的文件类型：" + ext + "（仅支持 pdf/doc/docx/jpg/jpeg/png）");
        }

        String storedName = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        Path userDir = baseDir.resolve("resume").resolve(String.valueOf(userId));
        try {
            Files.createDirectories(userDir);
            Path target = userDir.resolve(storedName);
            try (var in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
            String relative = "resume/" + userId + "/" + storedName;
            return new StoredFile(original, ext, relative, file.getSize());
        } catch (IOException e) {
            log.error("保存简历文件失败 userId={}, file={}", userId, original, e);
            throw new BusinessException("文件保存失败，请稍后重试");
        }
    }

    /**
     * 保存邮件附件字节（系统导入用）。
     * <p>
     * 与上传接口共用同一套目录/扩展名/路径安全规则，避免邮件导入产生越界路径。
     */
    public StoredFile store(Long userId, String originalName, byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new BusinessException("附件内容为空");
        }
        String original = originalName == null ? "unknown" : originalName;
        original = Paths.get(original).getFileName().toString();
        String ext = extensionOf(original);
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            throw new BusinessException("不支持的文件类型：" + ext + "（仅支持 pdf/doc/docx/jpg/jpeg/png）");
        }
        String storedName = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        Path userDir = baseDir.resolve("resume").resolve(String.valueOf(userId));
        try {
            Files.createDirectories(userDir);
            Files.write(userDir.resolve(storedName), bytes);
            String relative = "resume/" + userId + "/" + storedName;
            return new StoredFile(original, ext, relative, bytes.length);
        } catch (IOException e) {
            log.error("保存邮件简历附件失败 userId={}, file={}", userId, original, e);
            throw new BusinessException("附件保存失败，请稍后重试");
        }
    }

    /** 读取文件字节（重解析用） */
    public byte[] read(String relativePath) {
        try {
            return Files.readAllBytes(resolveSafely(relativePath));
        } catch (IOException e) {
            log.warn("读取简历文件失败 path={}: {}", relativePath, e.getMessage());
            throw new BusinessException("简历文件不存在或已被删除");
        }
    }

    /** 删除文件（忽略不存在的情况） */
    public void deleteQuietly(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            return;
        }
        try {
            Files.deleteIfExists(resolveSafely(relativePath));
        } catch (Exception e) {
            log.warn("删除简历文件失败 path={}: {}", relativePath, e.getMessage());
        }
    }

    /** 扩展名（小写，不含点） */
    public static String extensionOf(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** 图片扩展名 → MIME 类型 */
    public static String imageMimeType(String ext) {
        return switch (ext == null ? "" : ext.toLowerCase(Locale.ROOT)) {
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            default -> "application/octet-stream";
        };
    }

    /** 归一化并校验路径必须位于上传根目录内 */
    private Path resolveSafely(String relativePath) {
        Path target = baseDir.resolve(relativePath).normalize();
        if (!target.startsWith(baseDir)) {
            throw new BusinessException("非法的文件路径");
        }
        return target;
    }

    /** 落盘结果 */
    public record StoredFile(String originalName, String extension, String relativePath, long size) {
    }
}
