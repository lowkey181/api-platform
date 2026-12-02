 package com.api.apiadmin.service.file;

import com.api.apiadmin.config.Minio.StorageProperties;
import io.minio.*;
import io.minio.http.Method;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.InputStream;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class MinioFileStorageService {

    /**
     * 禁止上传的扩展名：浏览器可直接执行的 Web 类型。
     * 公共读 bucket 下这类文件会变成 stored XSS / 钓鱼载体。
     */
    private static final java.util.Set<String> BLOCKED_EXTENSIONS = java.util.Set.of(
            ".html", ".htm", ".svg", ".js", ".mjs", ".jsp", ".php", ".asp", ".aspx");

    private final StorageProperties properties;
    private MinioClient minioClient;

    @PostConstruct
    public void init() {
        try {
            StorageProperties.MinioConfig config = properties.getMinio();
            log.info("开始初始化 MinIO，endpoint: {}, bucket: {}", config.getEndpoint(), config.getBucket());

            // 验证配置
            if (config.getEndpoint() == null || config.getEndpoint().isEmpty()) {
                throw new IllegalArgumentException("MinIO endpoint 不能为空");
            }
            if (config.getAccessKey() == null || config.getAccessKey().isEmpty()) {
                throw new IllegalArgumentException("MinIO accessKey 不能为空");
            }
            if (config.getSecretKey() == null || config.getSecretKey().isEmpty()) {
                throw new IllegalArgumentException("MinIO secretKey 不能为空");
            }
            if (config.getBucket() == null || config.getBucket().isEmpty()) {
                throw new IllegalArgumentException("MinIO bucket 不能为空");
            }

            minioClient = MinioClient.builder()
                    .endpoint(config.getEndpoint())
                    .credentials(config.getAccessKey(), config.getSecretKey())
                    .build();

            // 检查 bucket 是否存在，不存在则创建
            boolean found = minioClient.bucketExists(BucketExistsArgs.builder()
                    .bucket(config.getBucket())
                    .build());

            if (!found) {
                log.info("Bucket '{}' 不存在，正在创建...", config.getBucket());
                minioClient.makeBucket(MakeBucketArgs.builder()
                        .bucket(config.getBucket())
                        .build());
            } else {
                log.info("Bucket '{}' 已存在", config.getBucket());
            }

            // 明确应用配置的访问策略，关闭公共读时主动清理历史匿名策略。
            if (config.isPublicRead()) {
                String policyJson = "{\n" +
                        "  \"Version\": \"2012-10-17\",\n" +
                        "  \"Statement\": [{\n" +
                        "    \"Effect\": \"Allow\",\n" +
                        "    \"Principal\": \"*\",\n" +
                        "    \"Action\": [\"s3:GetObject\"],\n" +
                        "    \"Resource\": [\"arn:aws:s3:::" + config.getBucket() + "/*\"]\n" +
                        "  }]\n" +
                        "}";
                minioClient.setBucketPolicy(SetBucketPolicyArgs.builder()
                        .bucket(config.getBucket())
                        .config(policyJson)
                        .build());
                log.info("Bucket '{}' 公共读策略设置成功", config.getBucket());
            } else {
                // 仅仅“不再设置”无法收回旧版本留下的匿名读取策略；必须主动删除。
                minioClient.deleteBucketPolicy(DeleteBucketPolicyArgs.builder()
                        .bucket(config.getBucket()).build());
                log.info("Bucket '{}' 已移除公共读策略", config.getBucket());
            }

            log.info("MinIO 初始化成功，endpoint: {}, bucket: {}", config.getEndpoint(), config.getBucket());
        } catch (Exception e) {
            log.error("MinIO 初始化失败：{}", e.getMessage(), e);
            throw new RuntimeException("MinIO 初始化失败：" + e.getMessage(), e);
        }
    }

    public String uploadFile(MultipartFile file) {
        return uploadFile(file, null);
    }

    public String uploadFile(MultipartFile file, String path) {
        try {
            String originalFilename = file.getOriginalFilename();
            if (originalFilename == null || originalFilename.isEmpty()) {
                throw new IllegalArgumentException("文件名不能为空");
            }
            assertAllowedType(originalFilename);

            // 保留用户可识别的原始文件名；同目录重名时再追加短序号，避免覆盖已有对象。
            // 根据文件类型自动分类到不同目录
            String typeDir = getFileTypeDirectory(file.getContentType(), originalFilename);
            String objectPrefix = (path != null ? path + "/" : "") + typeDir + "/" + java.time.LocalDate.now() + "/";
            String fileName = buildReadableFileName(originalFilename, objectPrefix);
            String objectName = objectPrefix + fileName;

            // 上传文件
            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(properties.getMinio().getBucket())
                    .object(objectName)
                    .stream(file.getInputStream(), file.getSize(), -1)
                    .contentType(file.getContentType())
                    .build());

            // 返回访问 URL
            String url = getUrl(objectName);
            log.info("文件上传成功：{}", url);
            return url;

        } catch (Exception e) {
            log.error("文件上传失败", e);
            throw new RuntimeException("文件上传失败：" + e.getMessage(), e);
        }
    }

    public void deleteFile(String url) {
        try {
            String objectName = extractObjectName(url);
            if (objectName != null) {
                minioClient.removeObject(RemoveObjectArgs.builder()
                        .bucket(properties.getMinio().getBucket())
                        .object(objectName)
                        .build());
                log.info("文件删除成功：{}", url);
            }
        } catch (Exception e) {
            log.error("文件删除失败", e);
            throw new RuntimeException("文件删除失败：" + e.getMessage(), e);
        }
    }

    public InputStream getFileInputStream(String url) {
        try {
            String objectName = extractObjectName(url);
            if (objectName != null) {
                return minioClient.getObject(GetObjectArgs.builder()
                        .bucket(properties.getMinio().getBucket())
                        .object(objectName)
                        .build());
            }
            return null;
        } catch (Exception e) {
            log.error("获取文件流失败", e);
            throw new RuntimeException("获取文件流失败：" + e.getMessage(), e);
        }
    }

    /**
     * 获取文件访问 URL
     */
//    private String getUrl(String objectName) throws Exception {
//        // 生成预签名 URL（有效期 7 天）
//        return minioClient.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder()
//                .method(Method.GET)
//                .bucket(properties.getMinio().getBucket())
//                .object(objectName)
//                .expiry(604800) // 7 天
//                .build());
//    }
    private String getUrl(String objectName) throws Exception {
        StorageProperties.MinioConfig config = properties.getMinio();

        // 构建公开访问 URL（永久有效）
        return config.getEndpoint() + "/" + config.getBucket() + "/" + objectName;
    }
    /**
     * 从 URL 中提取对象名称
     */
    private String extractObjectName(String url) {
        if (url == null || url.isEmpty()) {
            return null;
        }
        try {
            String bucket = properties.getMinio().getBucket();
            int index = url.indexOf(bucket);
            if (index != -1) {
                return url.substring(index + bucket.length() + 1);
            }
        } catch (Exception e) {
            log.error("解析对象名失败", e);
        }
        return null;
    }

    /**
     * 根据文件类型返回对应的目录
     * @param contentType MIME 类型
     * @param fileName 文件名
     * @return 目录名 (images/videos/archives/other)
     */
    private String getFileTypeDirectory(String contentType, String fileName) {
        if (contentType != null) {
            // 图片类型
            if (contentType.startsWith("image/")) {
                return "images";
            }
            // 视频类型
            if (contentType.startsWith("video/")) {
                return "videos";
            }
            // 压缩包类型
            if (contentType.startsWith("application/zip") ||
                contentType.startsWith("application/x-zip-compressed") ||
                contentType.startsWith("application/x-rar-compressed") ||
                contentType.startsWith("application/x-7z-compressed") ||
                contentType.startsWith("application/gzip") ||
                contentType.startsWith("application/x-tar")) {
                return "archives";
            }
        }
        
        // 如果 contentType 为空或不匹配，根据扩展名判断
        if (fileName != null && !fileName.isEmpty()) {
            String extension = fileName.substring(fileName.lastIndexOf(".")).toLowerCase();
            // 图片扩展名
            if (List.of(".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp").contains(extension)) {
                return "images";
            }
            // 视频扩展名
            if (List.of(".mp4", ".avi", ".mov", ".wmv", ".flv").contains(extension)) {
                return "videos";
            }
            // 压缩包扩展名
            if (List.of(".zip", ".rar", ".7z", ".gz", ".tar", ".tgz").contains(extension)) {
                return "archives";
            }
        }
        
        // 默认为 other 目录
        return "other";
    }

    /**
     * 上传合并后的文件到 MinIO
     */
    public String uploadMergedFile(File mergedFile, String originalFilename, String fileMd5) {
        try {
            // 分片上传同样保留原始文件名，避免列表和对象存储中只看到 MD5。
            assertAllowedType(originalFilename);

            // 根据文件类型自动分类到不同目录
            String contentType = java.nio.file.Files.probeContentType(mergedFile.toPath());
            // 如果无法识别 content type，使用默认值
            if (contentType == null) {
                contentType = "application/octet-stream";
            }
            String typeDir = getFileTypeDirectory(contentType, originalFilename);
            String objectPrefix = typeDir + "/" + java.time.LocalDate.now() + "/";
            String fileName = buildReadableFileName(originalFilename, objectPrefix);
            String objectName = objectPrefix + fileName;

            // 上传文件
            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(properties.getMinio().getBucket())
                    .object(objectName)
                    .stream(java.nio.file.Files.newInputStream(mergedFile.toPath()), mergedFile.length(), -1)
                    .contentType(contentType)
                    .build());

            // 返回访问 URL
            String url = getUrl(objectName);
            log.info("合并文件上传成功：{}", url);
            return url;

        } catch (Exception e) {
            log.error("合并文件上传失败", e);
            throw new RuntimeException("合并文件上传失败：" + e.getMessage(), e);
        }
    }

    private String buildReadableFileName(String originalFilename, String objectPrefix) {
        String name = originalFilename.replace('\\', '_').replace('/', '_').trim();
        name = name.replaceAll("[\\r\\n\\t]", "_");
        if (name.isBlank() || name.equals(".") || name.equals("..")) name = "unnamed-file";
        if (name.length() > 180) {
            int dot = name.lastIndexOf('.');
            String ext = dot > 0 ? name.substring(dot) : "";
            String base = dot > 0 ? name.substring(0, dot) : name;
            name = base.substring(0, Math.min(base.length(), 180 - ext.length())) + ext;
        }
        if (objectPrefix == null) return name;
        String candidate = name;
        int suffix = 1;
        while (objectExists(objectPrefix + candidate)) {
            int dot = name.lastIndexOf('.');
            String base = dot > 0 ? name.substring(0, dot) : name;
            String ext = dot > 0 ? name.substring(dot) : "";
            candidate = base + " (" + suffix++ + ")" + ext;
        }
        return candidate;
    }

    /** Web 可执行类型拒绝落库（大小写/空格后缀一并归一化判定）。 */
    private static void assertAllowedType(String filename) {
        if (filename == null) {
            throw new IllegalArgumentException("文件名不能为空");
        }
        String lower = filename.trim().toLowerCase(java.util.Locale.ROOT);
        int dot = lower.lastIndexOf('.');
        String ext = dot >= 0 ? lower.substring(dot) : "";
        if (BLOCKED_EXTENSIONS.contains(ext)) {
            throw new IllegalArgumentException("不支持的文件类型: " + ext);
        }
    }

    private boolean objectExists(String objectName) {
        try {
            minioClient.statObject(StatObjectArgs.builder().bucket(properties.getMinio().getBucket()).object(objectName).build());
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }
}
