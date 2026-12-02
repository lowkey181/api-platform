package com.api.apiadmin.controller.file;

import com.api.apiadmin.entity.FileInfo;
import com.api.apiadmin.mapper.FileInfoMapper;
import com.api.apiadmin.service.file.FileInfoService;
import com.api.apiadmin.service.file.FileStorageFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Slf4j
@RestController
@RequestMapping("/api/file/chunk")
@RequiredArgsConstructor
public class ChunkUploadController {
    private static final int MERGE_BUFFER_SIZE = 1024 * 1024;

    @Autowired
    private FileStorageFactory storageFactory;
    
    @Autowired
    private FileInfoMapper fileInfoMapper;
    
    @Autowired
    private FileInfoService fileInfoService;
    @Autowired
    private StringRedisTemplate redisTemplate;
    @Value("${app.chunk.session-expire-hours:6}")
    private long chunkSessionExpireHours;
    /** 单文件上限（默认 2GB）：分片是小请求拼大文件，必须显式封顶防灌盘 */
    @Value("${app.chunk.max-file-size-bytes:2147483648}")
    private long chunkMaxFileSizeBytes;
    @Value("${app.chunk.max-chunks:2000}")
    private int chunkMaxChunks;

    // 临时文件目录
    private static final String TEMP_DIR = System.getProperty("java.io.tmpdir") + "/file-upload/";
    private static final String CHUNK_KEY_PREFIX = "chunk:upload:";
    private static final String OWNER_KEY_PREFIX = "chunk:upload:owner:";

    /**
     * 初始化分片上传
     */
    @PostMapping("/init")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> initChunkUpload(
            @RequestParam String fileName,
            @RequestParam Long fileSize,
            @RequestParam String fileMd5,
            @RequestParam Integer totalChunks) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();

            // 文件中心仅接收 SDK ZIP/JAR 包，分片流程同样按扩展名白名单约束。
            if (!isAllowedSdkFileType(fileName)) {
                result.put("code", 400);
                result.put("message", "不支持的文件类型");
                return ResponseEntity.badRequest().body(result);
            }
            if (fileName == null || fileName.isBlank() || fileSize == null || fileSize < 0
                    || fileSize > chunkMaxFileSizeBytes
                    || fileMd5 == null || !fileMd5.matches("^[A-Fa-f0-9]{32}$")
                    || totalChunks == null || totalChunks < 1 || totalChunks > chunkMaxChunks) {
                result.put("code", 400);
                result.put("message", "invalid file parameters");
                return ResponseEntity.badRequest().body(result);
            }
            
            // 1. 检查文件是否已存在（秒传）
            FileInfo existFile = fileInfoMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<FileInfo>()
                    .eq(FileInfo::getFileMd5, fileMd5).eq(FileInfo::getCategory, "sdk")
            );
            
            if (existFile != null) {
                // 文件已存在，直接返回
                result.put("code", 200);
                result.put("data", "/api/file/sdk/download/" + existFile.getId());
                result.put("message", "秒传成功");
                result.put("isQuickUpload", true);
                return ResponseEntity.ok(result);
            }
            
            // 2. 创建临时目录
            String uploadId = UUID.randomUUID().toString().replace("-", "");
            String tempDirPath = TEMP_DIR + uploadId;
            File tempDir = new File(tempDirPath);
            if (!tempDir.exists()) {
                tempDir.mkdirs();
            }

            // 3. 在 Redis 创建分片上传会话（支持多实例）
            redisTemplate.opsForValue().set(buildOwnerRedisKey(uploadId), String.valueOf(userId));
            refreshChunkSession(uploadId);
            redisTemplate.expire(buildOwnerRedisKey(uploadId), chunkSessionExpireHours, TimeUnit.HOURS);
            
            result.put("code", 200);
            // 只返回 uploadId：服务端临时目录属于内部实现，不向客户端暴露。
            result.put("data", Map.of("uploadId", uploadId));
            result.put("message", "初始化成功");
            return ResponseEntity.ok(result);
            
        } catch (Exception e) {
            log.error("初始化分片上传失败", e);
            result.put("code", 500);
            result.put("message", "初始化失败：" + e.getMessage());
            return ResponseEntity.internalServerError().body(result);
        }
    }

    /**
     * 上传分片
     */
    @PostMapping("/upload")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> uploadChunk(
            @RequestParam String uploadId,
            @RequestParam Integer chunkIndex,
            @RequestParam String fileMd5,
            @RequestParam MultipartFile chunk) {
        if (!isValidUploadId(uploadId) || chunkIndex == null || chunkIndex < 0
                || fileMd5 == null || !fileMd5.matches("^[A-Fa-f0-9]{32}$")
                || chunk == null || chunk.isEmpty()) {
            Map<String, Object> invalid = new HashMap<>();
            invalid.put("code", 400);
            invalid.put("message", "invalid chunk parameters");
            return ResponseEntity.badRequest().body(invalid);
        }
        Long currentUserId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        if (!ownsUpload(uploadId, currentUserId)) {
            Map<String, Object> forbidden = new HashMap<>();
            forbidden.put("code", 403);
            forbidden.put("message", "upload session does not belong to user");
            return ResponseEntity.status(403).body(forbidden);
        }

        Map<String, Object> result = new HashMap<>();
        try {
            // 1. 获取临时目录路径
            String tempDirPath = TEMP_DIR + uploadId;
            File tempDir = new File(tempDirPath);
            if (!tempDir.exists()) {
                result.put("code", 400);
                result.put("message", "上传会话已过期，请重新上传");
                return ResponseEntity.badRequest().body(result);
            }
            
            // 2. 保存分片到临时目录
            String chunkFileName = String.format("%s_%d.chunk", fileMd5, chunkIndex);
            Path chunkPath = Paths.get(tempDirPath, chunkFileName);
            Files.copy(chunk.getInputStream(), chunkPath, StandardCopyOption.REPLACE_EXISTING);
            
            // 3. 记录已上传的分片
            redisTemplate.opsForSet().add(buildChunkRedisKey(uploadId), String.valueOf(chunkIndex));
            refreshChunkSession(uploadId);
            redisTemplate.expire(buildOwnerRedisKey(uploadId), chunkSessionExpireHours, TimeUnit.HOURS);
            
            log.info("分片 {}/{} 上传成功", chunkIndex, fileMd5);
            
            result.put("code", 200);
            result.put("message", "分片上传成功");
            return ResponseEntity.ok(result);
            
        } catch (Exception e) {
            log.error("上传分片失败", e);
            result.put("code", 500);
            result.put("message", "分片上传失败：" + e.getMessage());
            return ResponseEntity.internalServerError().body(result);
        }
    }

    /**
     * 合并分片
     */
    @PostMapping("/merge")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> mergeChunks(
            @RequestParam String uploadId,
            @RequestParam String fileName,
            @RequestParam String fileMd5,
            @RequestParam Long fileSize,
            @RequestParam Integer totalChunks,
            @RequestParam(required = false) String fileType) {
        Long currentUserId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        if (!isValidUploadId(uploadId) || fileName == null || fileName.isBlank()
                || fileMd5 == null || !fileMd5.matches("^[A-Fa-f0-9]{32}$")
                || fileSize == null || fileSize < 0 || fileSize > chunkMaxFileSizeBytes
                || totalChunks == null || totalChunks < 1 || totalChunks > chunkMaxChunks
                || !ownsUpload(uploadId, currentUserId)) {
            Map<String, Object> invalid = new HashMap<>();
            invalid.put("code", 400);
            invalid.put("message", "invalid upload parameters");
            return ResponseEntity.badRequest().body(invalid);
        }

        Map<String, Object> result = new HashMap<>();
        try {
            Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
            
            // 1. 获取临时目录
            String tempDirPath = TEMP_DIR + uploadId;
            File tempDir = new File(tempDirPath);
            if (!tempDir.exists()) {
                result.put("code", 400);
                result.put("message", "上传会话不存在或已过期");
                return ResponseEntity.badRequest().body(result);
            }
            
            // 2. 验证分片是否完整
            Long uploadedChunkCount = redisTemplate.opsForSet().size(buildChunkRedisKey(uploadId));
            if (uploadedChunkCount == null || uploadedChunkCount != totalChunks.longValue()) {
                result.put("code", 400);
                result.put("message", "分片不完整，请检查所有分片是否上传成功");
                return ResponseEntity.badRequest().body(result);
            }
            
            // 3. 合并分片（文件名带 uploadId 隔离：同 md5 并发上传不再共用一个合并文件）
            File mergedFile = new File(TEMP_DIR + uploadId + ".merged.tmp");
            try (OutputStream outputStream = new BufferedOutputStream(Files.newOutputStream(mergedFile.toPath()), MERGE_BUFFER_SIZE)) {
                for (int i = 0; i < totalChunks; i++) {
                    String chunkFileName = String.format("%s_%d.chunk", fileMd5, i);
                    Path chunkPath = Paths.get(tempDirPath, chunkFileName);
                    if (Files.exists(chunkPath)) {
                        try (InputStream inputStream = new BufferedInputStream(Files.newInputStream(chunkPath), MERGE_BUFFER_SIZE)) {
                            byte[] buffer = new byte[MERGE_BUFFER_SIZE];
                            int bytesRead;
                            while ((bytesRead = inputStream.read(buffer)) != -1) {
                                outputStream.write(buffer, 0, bytesRead);
                            }
                        }
                    } else {
                        result.put("code", 400);
                        result.put("message", "分片 " + i + " 不存在");
                        return ResponseEntity.badRequest().body(result);
                    }
                }
            }

            // 3.1 校验合并结果：大小与 md5 必须与声明一致，否则拒绝落库（并清理现场）
            if (mergedFile.length() != fileSize) {
                cleanupTempFiles(uploadId, mergedFile);
                result.put("code", 400);
                result.put("message", "合并后文件大小与声明不一致");
                return ResponseEntity.badRequest().body(result);
            }
            String mergedMd5;
            try (InputStream md5Stream = Files.newInputStream(mergedFile.toPath())) {
                mergedMd5 = org.springframework.util.DigestUtils.md5DigestAsHex(md5Stream);
            }
            if (!fileMd5.equalsIgnoreCase(mergedMd5)) {
                cleanupTempFiles(uploadId, mergedFile);
                result.put("code", 400);
                result.put("message", "合并后文件校验失败");
                return ResponseEntity.badRequest().body(result);
            }
            try (InputStream input = Files.newInputStream(mergedFile.toPath())) {
                byte[] signature = input.readNBytes(4);
                if (signature.length < 4 || signature[0] != 'P' || signature[1] != 'K'
                        || signature[2] != 3 || signature[3] != 4) {
                    cleanupTempFiles(uploadId, mergedFile);
                    result.put("code", 400);
                    result.put("message", "文件内容不是有效的 ZIP/JAR 包");
                    return ResponseEntity.badRequest().body(result);
                }
            }
            
            // 4. 将合并后的文件上传到 MinIO
            var storageService = storageFactory.getService();
            String url = storageService.uploadMergedFile(mergedFile, fileName, fileMd5);
            
            // 5. 保存文件信息到数据库
            FileInfo fileInfo = new FileInfo();
            fileInfo.setFileName(fileName);
            fileInfo.setFileMd5(fileMd5);
            fileInfo.setFileUrl(url);
            fileInfo.setFileSize(fileSize);
            fileInfo.setFileType(fileType);
            fileInfo.setStorageType("minio");
            fileInfo.setCategory("sdk");
            fileInfo.setUploaderId(userId);
            fileInfo.setCreateTime(java.time.LocalDateTime.now());
            fileInfoService.saveFileInfo(fileInfo);
            
            // 6. 清理临时文件
            cleanupTempFiles(uploadId, mergedFile);
            
            log.info("文件合并成功：{}", fileName);
            
            result.put("code", 200);
            result.put("data", "/api/file/sdk/download/" + fileInfo.getId());
            result.put("message", "上传成功");
            result.put("isQuickUpload", false);
            return ResponseEntity.ok(result);
            
        } catch (Exception e) {
            log.error("合并分片失败", e);
            result.put("code", 500);
            result.put("message", "合并失败：" + e.getMessage());
            return ResponseEntity.internalServerError().body(result);
        }
    }

    /**
     * 查询已上传的分片
     */
    @GetMapping("/chunks/{uploadId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> getUploadedChunks(@PathVariable String uploadId) {
        Map<String, Object> result = new HashMap<>();
        Long currentUserId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        if (!isValidUploadId(uploadId) || !ownsUpload(uploadId, currentUserId)) {
            result.put("code", 403);
            result.put("message", "upload session does not belong to user");
            return ResponseEntity.status(403).body(result);
        }
        try {
            Set<String> chunkSet = redisTemplate.opsForSet().members(buildChunkRedisKey(uploadId));
            Set<Integer> chunks = new HashSet<>();
            if (chunkSet != null) {
                for (String chunk : chunkSet) {
                    try {
                        chunks.add(Integer.parseInt(chunk));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            result.put("code", 200);
            result.put("data", chunks);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            result.put("code", 500);
            result.put("message", "查询失败：" + e.getMessage());
            return ResponseEntity.internalServerError().body(result);
        }
    }

    /**
     * 清理临时文件
     */
    private void cleanupTempFiles(String uploadId, File... extraFiles) throws IOException {
        // 清理分片目录
        String tempDirPath = TEMP_DIR + uploadId;
        File tempDir = new File(tempDirPath);
        if (tempDir.exists()) {
            File[] files = tempDir.listFiles();
            if (files != null) {
                for (File file : files) {
                    file.delete();
                }
            }
            tempDir.delete();
        }
        
        // 清理额外的临时文件
        for (File file : extraFiles) {
            if (file != null && file.exists()) {
                file.delete();
            }
        }
        
        // 清理 Redis 分片记录
        redisTemplate.delete(buildChunkRedisKey(uploadId));
        redisTemplate.delete(buildOwnerRedisKey(uploadId));
    }

    private String buildChunkRedisKey(String uploadId) {
        return CHUNK_KEY_PREFIX + uploadId;
    }

    private String buildOwnerRedisKey(String uploadId) {
        return OWNER_KEY_PREFIX + uploadId;
    }

    private boolean isValidUploadId(String uploadId) {
        return uploadId != null && uploadId.matches("^[A-Za-z0-9-]{16,64}$");
    }

    private boolean isAllowedSdkFileType(String fileName) {
        if (fileName == null || fileName.isBlank()) return false;
        String lower = fileName.trim().toLowerCase(java.util.Locale.ROOT);
        return lower.endsWith(".zip") || lower.endsWith(".jar");
    }

    private boolean ownsUpload(String uploadId, Long userId) {
        String owner = redisTemplate.opsForValue().get(buildOwnerRedisKey(uploadId));
        return owner != null && userId != null && owner.equals(String.valueOf(userId));
    }

    private void refreshChunkSession(String uploadId) {
        redisTemplate.expire(buildChunkRedisKey(uploadId), chunkSessionExpireHours, TimeUnit.HOURS);
    }
}
