package com.api.apiadmin.config;

import com.api.apiadmin.entity.AdminAuditLog;
import com.api.apiadmin.service.AdminAuditLogService;
import com.api.apiadmin.util.AuditMeta;
import jakarta.annotation.Resource;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 记录写请求的操作审计信息。
 * 过滤器覆盖所有写接口；高频内部请求按配置排除，审计失败不影响业务响应。
 */
@Slf4j
@Component
public class AuditLogFilter extends OncePerRequestFilter {

    @Resource
    private AdminAuditLogService adminAuditLogService;

    @Value("${audit.enabled:true}")
    private boolean enabled;

    /**
     * 不记录审计的路径前缀。默认值覆盖所有已知的高频内部调用。
     * 用前缀匹配而非精确匹配：文件上传的分块接口带动态路径，写死完整路径会漏。
     */
    // alipay/sync 是「查单」性质的高频调用（订单页每次点支付、支付完成页每次打开都会打），
    // 记进审计表意义不大却会把表灌满，故与 notify 一样排除。
    @Value("${audit.exclude-paths:/userInterfaceAuth/callApi,/userInterfaceAuth/refundCall,/api/callLog/log,/invoke,/alipay/notify,/alipay/sync,/api/file/upload,/api/file/chunk,/sign/generate,/mq/replay,/adminAuditLog,/actuator}")
    private List<String> excludePaths;

    private List<String> normalizedExcludes;

    private List<String> excludes() {
        if (normalizedExcludes == null) {
            List<String> list = new ArrayList<>();
            if (excludePaths != null) {
                for (String p : excludePaths) {
                    if (p != null && !p.isBlank()) {
                        list.add(p.trim());
                    }
                }
            }
            normalizedExcludes = list;
        }
        return normalizedExcludes;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (!enabled || shouldSkip(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        long start = System.currentTimeMillis();
        ContentCachingRequestWrapper wrapped = new ContentCachingRequestWrapper(request);
        Throwable failure = null;
        try {
            filterChain.doFilter(wrapped, response);
        } catch (IOException | ServletException | RuntimeException e) {
            failure = e;
            throw e;
        } catch (Error e) {
            failure = e;
            throw e;
        } finally {
            try {
                record(request, wrapped, response, start, failure);
            } catch (Exception e) {
                // 兜底：审计写不进去也只是记一行日志，不能把请求结果改掉
                log.error("操作审计处理异常，uri={}, reason={}", request.getRequestURI(), e.toString());
            }
        }
    }

    private boolean shouldSkip(HttpServletRequest request) {
        String method = request.getMethod();
        if (method == null) {
            return true;
        }
        String m = method.toUpperCase();
        // 只读请求不审计
        if ("GET".equals(m) || "HEAD".equals(m) || "OPTIONS".equals(m) || "TRACE".equals(m)) {
            return true;
        }
        String uri = request.getRequestURI();
        if (uri == null) {
            return true;
        }
        for (String prefix : excludes()) {
            // 同样按路径边界匹配，避免 /invokeX 被 /invoke 误伤（反之亦然）
            if (uri.equals(prefix) || uri.startsWith(prefix + "/") || uri.startsWith(prefix + "?")) {
                return true;
            }
        }
        return false;
    }

    private void record(HttpServletRequest request,
                        ContentCachingRequestWrapper wrapped,
                        HttpServletResponse response,
                        long start,
                        Throwable failure) {
        AdminAuditLog logEntity = new AdminAuditLog();
        String uri = request.getRequestURI();
        String method = request.getMethod();

        logEntity.setUri(AuditMeta.truncate(uri, 255));
        logEntity.setHttpMethod(method);
        logEntity.setModule(AuditMeta.resolveModule(uri));
        logEntity.setAction(AuditMeta.resolveAction(method));
        logEntity.setRequestParams(AuditMeta.maskParams(collectParams(request, wrapped)));
        logEntity.setClientIp(AuditMeta.clientIp(request));
        logEntity.setUserAgent(AuditMeta.truncate(request.getHeader("User-Agent"), AuditMeta.MAX_UA_LENGTH));
        logEntity.setDurationMs((int) Math.min(System.currentTimeMillis() - start, Integer.MAX_VALUE));

        int status = response.getStatus();
        logEntity.setResponseStatus(status);
        boolean success = failure == null && status >= 200 && status < 300;
        logEntity.setResult(success ? 1 : 0);
        if (!success) {
            String msg = failure != null ? failure.toString() : ("HTTP " + status);
            logEntity.setErrorMsg(AuditMeta.truncate(msg, AuditMeta.MAX_ERROR_LENGTH));
        }

        resolveOperator(logEntity);
        adminAuditLogService.write(logEntity);
    }

    /**
     * 操作人来自 JWT 过滤器塞进 SecurityContext 的 principal（用户 ID）。
     * 匿名请求拿不到 Long 型 principal，按 ANON 记，不写死 0 —— 0 容易被误当成真实用户。
     */
    private void resolveOperator(AdminAuditLog logEntity) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof Long userId)) {
            logEntity.setRole("ANON");
            return;
        }
        logEntity.setOperatorId(userId);
        boolean admin = false;
        if (auth.getAuthorities() != null) {
            for (GrantedAuthority authority : auth.getAuthorities()) {
                if ("ROLE_ADMIN".equals(authority.getAuthority())) {
                    admin = true;
                    break;
                }
            }
        }
        logEntity.setRole(admin ? "ADMIN" : "USER");
    }

    /**
     * 参数快照：优先请求体，其次表单参数，最后附 query string。
     * 请求体要先脱敏再截断（{@link AuditMeta#maskParams} 内部已按顺序处理）。
     */
    private String collectParams(HttpServletRequest request, ContentCachingRequestWrapper wrapped) {
        StringBuilder sb = new StringBuilder();
        byte[] body = wrapped.getContentAsByteArray();
        if (body != null && body.length > 0) {
            sb.append(new String(body, StandardCharsets.UTF_8));
        } else if (!request.getParameterMap().isEmpty()) {
            StringBuilder form = new StringBuilder();
            for (Map.Entry<String, String[]> entry : request.getParameterMap().entrySet()) {
                if (form.length() > 0) {
                    form.append('&');
                }
                form.append(entry.getKey()).append('=');
                String[] values = entry.getValue();
                form.append(values != null && values.length > 0 ? values[0] : "");
            }
            sb.append(form);
        }
        String query = request.getQueryString();
        if (query != null && !query.isBlank()) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append('?').append(query);
        }
        return sb.toString();
    }
}
