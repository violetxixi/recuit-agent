package com.recruit.infra.storage;

import com.recruit.common.util.MaskUtil;
import io.minio.BucketExistsArgs;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.http.Method;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.concurrent.TimeUnit;

/**
 * 对象存储适配器：local（默认）与 MinIO 两种实现。
 */
@Slf4j
@Service
public class StorageService {

    private final String type;
    private final Path localRoot;
    private final MinioClient minioClient;
    private final String bucket;
    private final boolean minioAvailable;

    public StorageService(@Value("${recruit.storage.type:local}") String type,
                          @Value("${recruit.storage.local-path:./data/storage}") String localPath,
                          @Value("${recruit.storage.minio.endpoint:http://localhost:9000}") String endpoint,
                          @Value("${recruit.storage.minio.access-key:recruit}") String accessKey,
                          @Value("${recruit.storage.minio.secret-key:recruit123}") String secretKey,
                          @Value("${recruit.storage.minio.bucket:recruit-agent}") String bucket) {
        this.type = type;
        this.localRoot = Paths.get(localPath).toAbsolutePath().normalize();
        this.bucket = bucket;
        MinioClient client = null;
        boolean ok = false;
        if ("minio".equalsIgnoreCase(type)) {
            try {
                client = MinioClient.builder().endpoint(endpoint).credentials(accessKey, secretKey).build();
                if (!client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) {
                    client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
                }
                ok = true;
            } catch (Exception e) {
                log.warn("MinIO 初始化失败，回退本地存储: {}", e.getMessage());
            }
        }
        this.minioClient = client;
        this.minioAvailable = ok;
    }

    public String store(byte[] content, String fileName, String contentType) {
        String ext = "";
        int dot = fileName == null ? -1 : fileName.lastIndexOf('.');
        if (dot >= 0) {
            ext = fileName.substring(dot);
        }
        String objectName = LocalDate.now() + "/" + MaskUtil.sha256(fileName + System.nanoTime()) + ext;
        if (minioAvailable) {
            try {
                minioClient.putObject(PutObjectArgs.builder()
                        .bucket(bucket)
                        .object(objectName)
                        .stream(new ByteArrayInputStream(content), content.length, -1)
                        .contentType(contentType == null ? "application/octet-stream" : contentType)
                        .build());
                return objectName;
            } catch (Exception e) {
                log.warn("MinIO 上传失败，回退本地存储: {}", e.getMessage());
            }
        }
        try {
            Path target = localRoot.resolve(objectName).normalize();
            if (!target.startsWith(localRoot)) {
                throw new IllegalStateException("非法存储路径");
            }
            Files.createDirectories(target.getParent());
            Files.write(target, content);
            return objectName;
        } catch (Exception e) {
            throw new IllegalStateException("附件存储失败", e);
        }
    }

    public byte[] read(String objectName) {
        if (minioAvailable) {
            try (var in = minioClient.getObject(io.minio.GetObjectArgs.builder()
                    .bucket(bucket).object(objectName).build())) {
                return in.readAllBytes();
            } catch (Exception e) {
                throw new IllegalStateException("读取附件失败", e);
            }
        }
        try {
            Path target = localRoot.resolve(objectName).normalize();
            if (!target.startsWith(localRoot)) {
                throw new IllegalStateException("非法存储路径");
            }
            return Files.readAllBytes(target);
        } catch (Exception e) {
            throw new IllegalStateException("读取附件失败", e);
        }
    }

    public String presignedUrl(String objectName) {
        if (minioAvailable) {
            try {
                return minioClient.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder()
                        .method(Method.GET).bucket(bucket).object(objectName)
                        .expiry(5, TimeUnit.MINUTES).build());
            } catch (Exception e) {
                log.warn("生成签名 URL 失败: {}", e.getMessage());
            }
        }
        return null;
    }
}
