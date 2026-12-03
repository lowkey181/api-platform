package com.api.apiadmin.controller.file;

import com.api.apiadmin.config.JwtAuthenticationFilter;
import com.api.apiadmin.entity.FileInfo;
import com.api.apiadmin.mapper.FileInfoMapper;
import com.api.apiadmin.service.file.FileInfoService;
import com.api.apiadmin.service.file.FileStorageFactory;
import com.api.apiadmin.service.file.MinioFileStorageService;
import com.api.apiadmin.service.file.MinioManageService;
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
import org.springframework.data.redis.core.ListOperations;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
/**
 * FileUploadController 接口测试（@WebMvcTest 切片）。
 * 控制器依赖 FileStorageFactory / MinioManageService / FileInfoMapper / FileInfoService，全部 @MockitoBean 替掉。
 * 端点都有 @PreAuthorize（hasAnyRole/hasRole），统一注入 ROLE_ADMIN 的 Long principal。
 * 覆盖：列表/全量/重命名/删除（走 MinIO mock 或 void 方法），以及上传的“空文件 400”与“秒传”两条关键分支
 * （秒传路径不触发真实 MinIO 上传，只需 fileInfoMapper 返回已存在记录）。
 */
@WebMvcTest(controllers = FileUploadController.class,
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
@MockitoSettings(strictness = Strictness.LENIENT)
class FileUploadControllerTest {

    private static final Long USER_ID = 1L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private FileStorageFactory storageFactory;
    @MockitoBean
    private MinioManageService minioManageService;
    @MockitoBean
    private FileInfoMapper fileInfoMapper;
    @MockitoBean
    private FileInfoService fileInfoService;

    @BeforeEach
    void setUp() {
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(new UsernamePasswordAuthenticationToken(USER_ID, null,
                AuthorityUtils.createAuthorityList("ROLE_ADMIN")));
        SecurityContextHolder.setContext(ctx);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("/api/file/list：分页列表")
    void listFiles() throws Exception {
        when(minioManageService.listFilesByPage(anyInt(), anyInt(), any())).thenReturn(List.of());
        when(minioManageService.countFilesByPrefix(any())).thenReturn(0L);
        mockMvc.perform(get("/api/file/list"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/api/file/all：全量列表")
    void listAllFiles() throws Exception {
        when(minioManageService.listFilesByPrefix(any())).thenReturn(List.of());
        mockMvc.perform(get("/api/file/all"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/api/file/rename：扩展名一致 → 成功")
    void renameFile() throws Exception {
        // renameFile 是 void 方法，mock 默认 no-op；扩展名均为 txt，校验通过
        mockMvc.perform(put("/api/file/rename")
                        .param("oldObjectName", "a.txt").param("newFileName", "b.txt"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/api/file/delete：删除成功")
    void deleteFile() throws Exception {
        MinioFileStorageService minioMock = Mockito.mock(MinioFileStorageService.class);
        when(storageFactory.getService()).thenReturn(minioMock);
        mockMvc.perform(delete("/api/file/delete").param("url", "http://minio.test/x.txt"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/api/file/upload：空文件 → 400")
    void upload_empty() throws Exception {
        MockMultipartFile empty = new MockMultipartFile("file", "", "application/octet-stream", new byte[0]);
        mockMvc.perform(multipart("/api/file/upload").file(empty).param("fileMd5", "abc"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400));
    }

    @Test
    @DisplayName("/api/file/upload：文件已存在（秒传）→ 200 + isQuickUpload=true")
    void upload_quick() throws Exception {
        FileInfo exist = new FileInfo();
        exist.setFileUrl("http://minio.test/existing.txt");
        when(fileInfoMapper.selectOne(any())).thenReturn(exist);

        MockMultipartFile f = new MockMultipartFile("file", "a.txt", "text/plain", "hello".getBytes());
        mockMvc.perform(multipart("/api/file/upload").file(f).param("fileMd5", "abc123"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.isQuickUpload").value(true))
                .andExpect(jsonPath("$.data").value("http://minio.test/existing.txt"));
    }
}