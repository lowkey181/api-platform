package com.api.apiadmin.controller.file;

import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.FileInfo;
import com.api.apiadmin.mapper.FileInfoMapper;
import com.api.apiadmin.service.file.FileInfoService;
import com.api.apiadmin.service.file.FileStorageFactory;
import com.api.apiadmin.service.file.MinioFileStorageService;
import com.api.apiadmin.service.file.MinioManageService;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.core.io.InputStreamResource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/file")
@RequiredArgsConstructor
public class FileUploadController {

    private final FileStorageFactory storageFactory;
    @Autowired
    private MinioManageService minioManageService;
    @Autowired
    private FileInfoMapper fileInfoMapper;
    @Autowired
    private FileInfoService fileInfoService;
    // 允许的压缩包扩展名
    private static final Set<String> ALLOWED_SDK_EXTENSIONS = Set.of(".zip", ".jar");
    /**
     * 单文件上传（支持秒传）
     */
    @PostMapping("/upload")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> uploadFile(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "fileMd5", required = false) String fileMd5) {
        MinioFileStorageService storageService = storageFactory.getService();
        Map<String, Object> result = new HashMap<>();
        try {
            if (file.isEmpty()) {
                result.put("code", 400);
                result.put("message", "文件不能为空");
                return ResponseEntity.badRequest().body(result);
            }

            // 验证文件
            String validationError = validateFile(file);
            if (validationError != null) {
                result.put("code", 400);
                result.put("message", validationError);
                return ResponseEntity.badRequest().body(result);
            }

            // MD5 用于秒传和去重，必须以服务端实际内容为准，不能信任客户端声明值。
            String actualMd5;
            try (InputStream content = file.getInputStream()) {
                actualMd5 = calculateMD5(content);
            }
            if (fileMd5 != null && !fileMd5.isBlank() && !fileMd5.matches("(?i)^[a-f0-9]{32}$")) {
                result.put("code", 400);
                result.put("message", "文件摘要格式无效");
                return ResponseEntity.badRequest().body(result);
            }
            if (fileMd5 != null && !fileMd5.isBlank() && !actualMd5.equalsIgnoreCase(fileMd5)) {
                result.put("code", 400);
                result.put("message", "文件摘要校验失败");
                return ResponseEntity.badRequest().body(result);
            }
            fileMd5 = actualMd5;

            // 1. 检查数据库是否已存在相同 MD5 的文件
            FileInfo existFile = fileInfoMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<FileInfo>()
                    .eq(FileInfo::getFileMd5, fileMd5).eq(FileInfo::getCategory, "sdk")
            );

            if (existFile != null) {
                // 文件已存在，直接返回已有 URL（秒传成功）
                result.put("code", 200);
                result.put("data", "/api/file/sdk/download/" + existFile.getId());
                result.put("message", "秒传成功");
                result.put("isQuickUpload", true);
                return ResponseEntity.ok(result);
            }

            // 2. 文件不存在，执行正常上传流程
            String url = storageService.uploadFile(file);
            
            // 3. 保存文件信息到数据库
            Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
            FileInfo fileInfo = new FileInfo();
            fileInfo.setFileName(file.getOriginalFilename());
            fileInfo.setFileMd5(fileMd5);
            fileInfo.setFileUrl(url);
            fileInfo.setFileSize(file.getSize());
            fileInfo.setFileType(file.getContentType());
            fileInfo.setStorageType("minio");
            fileInfo.setCategory("sdk");
            fileInfo.setObjectName(extractObjectName(url));
            fileInfo.setUploaderId(userId);
            fileInfo.setCreateTime(LocalDateTime.now());
            
            fileInfoService.saveFileInfo(fileInfo);

            result.put("code", 200);
            result.put("data", "/api/file/sdk/download/" + fileInfo.getId());
            result.put("message", "上传成功");
            result.put("isQuickUpload", false);
            return ResponseEntity.ok(result);

        } catch (Exception e) {
            result.put("code", 500);
            result.put("message", "上传失败：" + e.getMessage());
            return ResponseEntity.internalServerError().body(result);
        }
    }

    /**
     * 计算文件的 MD5 值
     */
    private String calculateMD5(InputStream inputStream) throws NoSuchAlgorithmException, IOException {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] buffer = new byte[8192];
        int bytesRead;
        
        while ((bytesRead = inputStream.read(buffer)) != -1) {
            md.update(buffer, 0, bytesRead);
        }
        
        byte[] digestBytes = md.digest();
        StringBuilder sb = new StringBuilder();
        for (byte b : digestBytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    /**
     * 从 URL 中提取对象名称
     */
    private String extractObjectName(String url) {
        if (url == null || url.isEmpty()) {
            return null;
        }
        try {
            // 假设 URL 格式为：http://endpoint/bucket/objectName
            int thirdSlashIndex = 0;
            int count = 0;
            for (int i = 0; i < url.length(); i++) {
                if (url.charAt(i) == '/') {
                    count++;
                    if (count == 3) {
                        thirdSlashIndex = i;
                        break;
                    }
                }
            }
            return url.substring(thirdSlashIndex + 1);
        } catch (Exception e) {
            return null;
        }
    }
    /**
     * 验证文件（类型和大小）
     */
    private String validateFile(MultipartFile file) {
        String originalFilename = file.getOriginalFilename();

        // 检查文件名
        if (originalFilename == null || originalFilename.isEmpty()) {
            return "文件名不能为空";
        }

        // 检查文件大小（500MB）
        long maxSize = 500 * 1024 * 1024;
        if (file.getSize() > maxSize) {
            return "文件大小不能超过 500MB";
        }

        // 检查文件扩展名
        String extension = getFileExtension(originalFilename).toLowerCase(java.util.Locale.ROOT);

        if (!ALLOWED_SDK_EXTENSIONS.contains(extension)) return "文件中心仅支持 ZIP/JAR 格式的 SDK 包";
        try (InputStream input = file.getInputStream()) {
            byte[] signature = input.readNBytes(4);
            if (signature.length < 4 || signature[0] != 'P' || signature[1] != 'K'
                    || signature[2] != 3 || signature[3] != 4) {
                return "文件内容不是有效的 ZIP/JAR 包";
            }
        } catch (IOException e) {
            return "无法读取上传文件";
        }
        return null;
    }

    /**
     * 获取文件扩展名
     */
    private String getFileExtension(String filename) {
        int lastDotIndex = filename.lastIndexOf(".");
        if (lastDotIndex == -1 || lastDotIndex == filename.length() - 1) {
            return "";
        }
        return filename.substring(lastDotIndex);
    }

    /**
     * 多文件上传
     */
    @PostMapping("/uploads")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> uploadFiles(@RequestParam("files") MultipartFile[] files) {
        MinioFileStorageService storageService = storageFactory.getService();

        Map<String, Object> result = new HashMap<>();
        try {
            if (files == null || files.length == 0) {
                result.put("code", 400);
                result.put("message", "文件不能为空");
                return ResponseEntity.badRequest().body(result);
            }

            java.util.List<String> urls = new java.util.ArrayList<>();
            Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
            for (MultipartFile file : files) {
                if (file == null || file.isEmpty()) {
                    result.put("code", 400);
                    result.put("message", "文件不能为空");
                    return ResponseEntity.badRequest().body(result);
                }
                String validationError = validateFile(file);
                if (validationError != null) {
                    result.put("code", 400);
                    result.put("message", validationError);
                    return ResponseEntity.badRequest().body(result);
                }
            }
            for (MultipartFile file : files) {
                if (!file.isEmpty()) {
                    String url = storageService.uploadFile(file);
                    FileInfo info = new FileInfo();
                    info.setFileName(file.getOriginalFilename());
                    try (InputStream content = file.getInputStream()) {
                        info.setFileMd5(calculateMD5(content));
                    }
                    info.setFileUrl(url); info.setFileSize(file.getSize()); info.setFileType(file.getContentType());
                    info.setStorageType("minio"); info.setCategory("sdk"); info.setObjectName(extractObjectName(url));
                    info.setUploaderId(userId); info.setCreateTime(LocalDateTime.now());
                    fileInfoService.saveFileInfo(info);
                    urls.add("/api/file/sdk/download/" + info.getId());
                }
            }

            result.put("code", 200);
            result.put("data", urls);
            result.put("message", "批量上传成功");
            return ResponseEntity.ok(result);

        } catch (Exception e) {
            result.put("code", 500);
            result.put("message", "上传失败：" + e.getMessage());
            return ResponseEntity.internalServerError().body(result);
        }
    }

    /**
     * 删除文件
     */
    @DeleteMapping("/delete")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> deleteFile(@RequestParam("url") String url) {
        MinioFileStorageService storageService = storageFactory.getService();

        Map<String, Object> result = new HashMap<>();
        try {
            if (url == null || !url.matches("^/api/file/sdk/download/\\d+$")) {
                result.put("code", 400);
                result.put("message", "无效的 SDK 文件标识");
                return ResponseEntity.badRequest().body(result);
            }
            Long id = Long.parseLong(url.substring(url.lastIndexOf('/') + 1));
            FileInfo storedFile = fileInfoMapper.selectById(id);
            if (storedFile == null || !"sdk".equals(storedFile.getCategory())) {
                return ResponseEntity.notFound().build();
            }
            storageService.deleteFile(storedFile.getFileUrl());
            fileInfoMapper.deleteById(storedFile.getId());
            result.put("code", 200);
            result.put("message", "删除成功");
            return ResponseEntity.ok(result);

        } catch (Exception e) {
            result.put("code", 500);
            result.put("message", "删除失败：" + e.getMessage());
            return ResponseEntity.internalServerError().body(result);
        }
    }

    /**
     * 获取文件列表（不依赖数据库）
     */
    @GetMapping("/list")
    @PreAuthorize("isAuthenticated()")
    public SaResult listFiles(
            @RequestParam(value = "prefix", required = false) String prefix,
            @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize
    ) {
        try {
            // 文件中心只展示数据库登记的平台 SDK；避免暴露对象存储中的其他对象和不可下载的直链。
            int safePage = Math.max(1, pageNum);
            int safeSize = Math.max(1, Math.min(pageSize, 100));
            Page<FileInfo> sdkPage = fileInfoMapper.selectPage(new Page<>(safePage, safeSize),
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<FileInfo>()
                            .eq(FileInfo::getCategory, "sdk").orderByDesc(FileInfo::getCreateTime));
            List<FileInfo> fileList = sdkPage.getRecords();
            fileList.forEach(item -> item.setFileUrl("/api/file/sdk/download/" + item.getId()));

            Map<String, Object> pageData = new HashMap<>();
            pageData.put("list", fileList);
            pageData.put("total", sdkPage.getTotal());
            pageData.put("pageNum", safePage);
            pageData.put("pageSize", safeSize);

            return SaResult.ok().setData(pageData);
        } catch (Exception e) {
            return SaResult.error("获取文件列表失败：" + e.getMessage());
        }
    }

    /** SDK 下载走应用鉴权与私有 MinIO 流，而不是给客户端永久对象 URL。 */
    @GetMapping("/sdk/download/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<InputStreamResource> downloadSdk(@PathVariable Long id) {
        FileInfo file = fileInfoMapper.selectById(id);
        if (file == null || !"sdk".equals(file.getCategory())) return ResponseEntity.notFound().build();
        try {
            InputStream stream = storageFactory.getService().getFileInputStream(file.getFileUrl());
            if (stream == null) return ResponseEntity.notFound().build();
            String safeName = file.getFileName().replaceAll("[\\r\\n\\\"]", "_");
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeName + "\"")
                    .body(new InputStreamResource(stream));
        } catch (Exception e) { return ResponseEntity.notFound().build(); }
    }

    /**
     * 获取所有文件（不分页，适合小数据量）
     */
    @GetMapping("/all")
    @PreAuthorize("hasRole('ADMIN')")
    public SaResult listAllFiles(
            @RequestParam(value = "prefix", required = false) String prefix
    ) {
        try {
            List<FileInfo> fileList = fileInfoMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<FileInfo>()
                    .eq(FileInfo::getCategory, "sdk").orderByDesc(FileInfo::getCreateTime));
            fileList.forEach(item -> item.setFileUrl("/api/file/sdk/download/" + item.getId()));
            return SaResult.ok().setData(fileList);
        } catch (Exception e) {
            return SaResult.error("获取文件列表失败：" + e.getMessage());
        }
    }

    /**
     * 重命名文件
     */
    @PutMapping("/rename")
    @PreAuthorize("hasRole('ADMIN')")
    public SaResult renameFile(
            @RequestParam("oldObjectName") String oldObjectName,
            @RequestParam("newFileName") String newFileName
    ) {
        try {
            // 验证新文件名
            if (newFileName == null || newFileName.trim().isEmpty()) {
                return SaResult.error("新文件名不能为空");
            }
            
            // 验证扩展名是否一致
            String oldExtension = getFileExtension1(oldObjectName);
            String newExtension = getFileExtension1(newFileName);
            if (!oldExtension.equalsIgnoreCase(newExtension)) {
                return SaResult.error("不能修改文件扩展名");
            }
            
            minioManageService.renameFile(oldObjectName, newFileName);
            return SaResult.ok("重命名成功");
        } catch (IllegalArgumentException e) {
            return SaResult.error(e.getMessage());
        } catch (Exception e) {
            return SaResult.error("重命名失败：" + e.getMessage());
        }
    }

    /**
     * 获取文件扩展名
     */
    private String getFileExtension1(String filename) {
        int dotIndex = filename.lastIndexOf(".");
        if (dotIndex != -1 && dotIndex < filename.length() - 1) {
            return filename.substring(dotIndex + 1);
        }
        return "";
    }
}
