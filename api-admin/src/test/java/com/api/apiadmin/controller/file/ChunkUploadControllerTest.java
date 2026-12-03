package com.api.apiadmin.controller.file;

import com.api.apiadmin.config.JwtAuthenticationFilter;
import com.api.apiadmin.entity.FileInfo;
import com.api.apiadmin.mapper.FileInfoMapper;
import com.api.apiadmin.service.file.FileInfoService;
import com.api.apiadmin.service.file.FileStorageFactory;
import com.api.apiadmin.service.file.MinioFileStorageService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 使用 {@code @WebMvcTest} 验证分片上传接口。 */
@WebMvcTest(controllers = ChunkUploadController.class,
        excludeAutoConfiguration = {
                SecurityAutoConfiguration.class,
                SecurityFilterAutoConfiguration.class,
                UserDetailsServiceAutoConfiguration.class
        },
        excludeFilters = {
                @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = {
                        JwtAuthenticationFilter.class
                })
        })
class ChunkUploadControllerTest {

    private static final Long USER_ID = 1L;
    // 必须与 ChunkUploadController 里的 TEMP_DIR 保持一致
    private static final String TEMP_DIR = System.getProperty("java.io.tmpdir") + "/file-upload/";
    private static final String VALID_MD5 = "abcdef0123456789abcdef0123456789";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private FileStorageFactory storageFactory;
    @MockitoBean
    private FileInfoMapper fileInfoMapper;
    @MockitoBean
    private FileInfoService fileInfoService;
    @MockitoBean
    private StringRedisTemplate redisTemplate;
    @MockitoBean
    private ValueOperations<String, String> valueOperations;
    @MockitoBean
    private SetOperations<String, String> setOperations;

    @BeforeEach
    void setUp() {
        // 注入 Long 型 principal（控制器里 (Long) getPrincipal()）
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        // 控制器方法上有 @PreAuthorize("hasAnyRole('ADMIN','USER')")，必须带角色权限才能过方法级安全
        ctx.setAuthentication(new UsernamePasswordAuthenticationToken(USER_ID, null,
                AuthorityUtils.createAuthorityList("ROLE_USER")));
        SecurityContextHolder.setContext(ctx);

        // Redis 深桩
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        // 默认“当前用户就是 owner”，需要越权场景的用例再覆盖
        when(valueOperations.get(anyString())).thenReturn(String.valueOf(USER_ID));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("初始化：文件已存在（秒传）→ isQuickUpload=true")
    void init_existingMd5_quickUpload() throws Exception {
        FileInfo exist = new FileInfo();
        exist.setFileUrl("http://minio.test/existing.txt");
        when(fileInfoMapper.selectOne(any())).thenReturn(exist);

        mockMvc.perform(post("/api/file/chunk/init")
                        .param("fileName", "a.txt")
                        .param("fileSize", "123")
                        .param("fileMd5", VALID_MD5)
                        .param("totalChunks", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.isQuickUpload").value(true))
                .andExpect(jsonPath("$.data").value("http://minio.test/existing.txt"));
    }

    @Test
    @DisplayName("初始化：新文件 → 返回 uploadId（响应中不含 isQuickUpload 字段）")
    void init_newFile_returnsUploadId() throws Exception {
        when(fileInfoMapper.selectOne(any())).thenReturn(null);

        mockMvc.perform(post("/api/file/chunk/init")
                        .param("fileName", "b.txt")
                        .param("fileSize", "123")
                        .param("fileMd5", VALID_MD5)
                        .param("totalChunks", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.uploadId").isNotEmpty())
                // 控制器只在“秒传”分支放 isQuickUpload；新文件分支不带该字段，锁定此契约
                .andExpect(jsonPath("$.isQuickUpload").doesNotExist());
    }

    @Test
    @DisplayName("上传分片：参数非法 → 400")
    void upload_invalidParams_400() throws Exception {
        MockMultipartFile chunk = new MockMultipartFile("chunk", "1.bin", "application/octet-stream", "x".getBytes());
        mockMvc.perform(multipart("/api/file/chunk/upload")
                        .file(chunk)
                        .param("uploadId", "bad id!") // 不满足 [A-Za-z0-9-]{16,64}
                        .param("chunkIndex", "0")
                        .param("fileMd5", VALID_MD5))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    @DisplayName("上传分片：uploadId 不属于当前用户 → 403")
    void upload_wrongOwner_403() throws Exception {
        // 覆盖 setUp 的默认 owner，模拟“会话属于别人”
        when(valueOperations.get(anyString())).thenReturn("999");

        MockMultipartFile chunk = new MockMultipartFile("chunk", "1.bin", "application/octet-stream", "x".getBytes());
        mockMvc.perform(multipart("/api/file/chunk/upload")
                        .file(chunk)
                        .param("uploadId", "testuploadid0001")
                        .param("chunkIndex", "0")
                        .param("fileMd5", VALID_MD5))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    @DisplayName("上传分片：合法且属主正确 → 200（真实写入临时分片）")
    void upload_valid_200() throws Exception {
        String uploadId = "testuploadid0001";
        Files.createDirectories(Paths.get(TEMP_DIR + uploadId)); // 模拟 init 已建好临时目录

        MockMultipartFile chunk = new MockMultipartFile("chunk", "1.bin", "application/octet-stream", "hello".getBytes());
        mockMvc.perform(multipart("/api/file/chunk/upload")
                        .file(chunk)
                        .param("uploadId", uploadId)
                        .param("chunkIndex", "0")
                        .param("fileMd5", VALID_MD5))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("合并：分片不完整 → 400")
    void merge_incompleteChunks_400() throws Exception {
        String uploadId = "testuploadid0001";
        Files.createDirectories(Paths.get(TEMP_DIR + uploadId));
        when(setOperations.size(anyString())).thenReturn(0L); // 已传 0 片 ≠ totalChunks

        mockMvc.perform(post("/api/file/chunk/merge")
                        .param("uploadId", uploadId)
                        .param("fileName", "c.txt")
                        .param("fileMd5", VALID_MD5)
                        .param("fileSize", "10")
                        .param("totalChunks", "2"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    @DisplayName("合并：分片完整 → 200 并返回存储 URL（MinIO 用 mock 替掉）")
    void merge_complete_200() throws Exception {
        String uploadId = "testuploadid0001";
        int totalChunks = 2;
        // 预建临时目录与真实分片文件，让控制器的合并读取能跑通
        Files.createDirectories(Paths.get(TEMP_DIR + uploadId));
        for (int i = 0; i < totalChunks; i++) {
            Files.write(Paths.get(TEMP_DIR + uploadId, String.format("%s_%d.chunk", VALID_MD5, i)), ("chunk" + i).getBytes());
        }
        when(setOperations.size(anyString())).thenReturn((long) totalChunks);

        // 用 mock 替掉 MinIO 上传，避免真实网络/存储依赖
        MinioFileStorageService minioMock = Mockito.mock(MinioFileStorageService.class);
        when(storageFactory.getService()).thenReturn(minioMock);
        when(minioMock.uploadMergedFile(any(File.class), anyString(), anyString()))
                .thenReturn("http://minio.test/merged-url");

        mockMvc.perform(post("/api/file/chunk/merge")
                        .param("uploadId", uploadId)
                        .param("fileName", "c.txt")
                        .param("fileMd5", VALID_MD5)
                        .param("fileSize", "10")
                        .param("totalChunks", String.valueOf(totalChunks)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value("http://minio.test/merged-url"));
    }

    @Test
    @DisplayName("查询已上传分片：返回分片索引集合")
    void getUploadedChunks_returnsSet() throws Exception {
        when(setOperations.members(anyString())).thenReturn(Set.of("0", "1"));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/file/chunk/chunks/testuploadid0001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
    }
}
