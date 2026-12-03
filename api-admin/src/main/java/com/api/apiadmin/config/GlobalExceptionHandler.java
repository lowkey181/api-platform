package com.api.apiadmin.config;

import com.alipay.api.AlipayApiException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.UUID;

/**
 * 全局异常处理。
 *
 * <p>将业务异常转换为统一 JSON 响应，保留可读错误信息供前端展示。
 *
 * <p>几条约定：
 * <ul>
 *   <li><b>返回真实 HTTP 状态码</b>（400/403/404/405/500…），不一律 200。
 *       包装成 200 会让网关监控和审计的响应码失真，出问题看不出来。</li>
 *   <li><b>响应体仍是 {code, msg, data}</b>，与 {@link Result} 一致，前端能直接读 msg。
 *       配套前端改动见 utils/request.ts —— 错误分支会优先取 body 里的 msg。</li>
 *   <li><b>绝不把堆栈抛给前端</b>。5xx 只回一句通用文案 + 8 位 ref，
 *       完整堆栈记在日志里，用 ref 对得上。</li>
 *   <li><b>4xx 只记 warn 不带堆栈</b>。参数错误是客户端问题，打堆栈只会淹没有用的日志。</li>
 * </ul>
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final String SERVER_ERROR_MSG = "服务端异常，请稍后重试";

    // 业务异常：Service 层最常抛的两种，语义就是"参数/状态不合法"

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<Object> handleIllegalState(RuntimeException e, HttpServletRequest request) {
        String msg = e.getMessage() == null || e.getMessage().isBlank() ? "请求参数不合法" : e.getMessage();
        log.warn("业务参数异常: {} {} -> {}", request.getMethod(), request.getRequestURI(), msg);
        return json(HttpStatus.BAD_REQUEST, msg);
    }

    // 权限

    /**
     * 区分「没登录」和「没权限」：
     * 匿名访问受保护接口应给 401 让前端跳登录，已登录但权限不够才是 403。
     * 都返回 403 的话，前端会提示"没有权限"却不跳转，用户卡在原地。
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Object> handleAccessDenied(AccessDeniedException e, HttpServletRequest request) {
        boolean anonymous = isAnonymous();
        int code = anonymous ? 401 : 403;
        String msg = anonymous ? "请先登录" : "没有权限执行该操作";
        log.warn("权限拒绝: {} {} -> {}", request.getMethod(), request.getRequestURI(), code);
        return json(HttpStatus.valueOf(code), msg);
    }

    // 请求参数/协议错误：这些在开发期最常见，提示必须带上具体字段名

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Object> handleMissingParam(MissingServletRequestParameterException e, HttpServletRequest request) {
        String msg = "缺少参数 " + e.getParameterName() + "（" + e.getMethodParameter().getParameterType().getSimpleName() + "）";
        log.warn("缺少参数: {} {} -> {}", request.getMethod(), request.getRequestURI(), msg);
        return json(HttpStatus.BAD_REQUEST, msg);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Object> handleTypeMismatch(MethodArgumentTypeMismatchException e, HttpServletRequest request) {
        String msg = "参数 " + e.getName() + " 类型不正确：" + String.valueOf(e.getValue());
        log.warn("参数类型错误: {} {} -> {}", request.getMethod(), request.getRequestURI(), msg);
        return json(HttpStatus.BAD_REQUEST, msg);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Object> handleUnreadableBody(HttpMessageNotReadableException e, HttpServletRequest request) {
        log.warn("请求体解析失败: {} {}", request.getMethod(), request.getRequestURI());
        return json(HttpStatus.BAD_REQUEST, "请求体格式错误，无法解析");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Object> handleNotValid(MethodArgumentNotValidException e, HttpServletRequest request) {
        String msg = e.getBindingResult().getFieldErrors().isEmpty()
                ? "参数校验未通过"
                : e.getBindingResult().getFieldErrors().get(0).getField() + " "
                  + e.getBindingResult().getFieldErrors().get(0).getDefaultMessage();
        log.warn("参数校验失败: {} {} -> {}", request.getMethod(), request.getRequestURI(), msg);
        return json(HttpStatus.BAD_REQUEST, msg);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Object> handleMethodNotSupported(HttpRequestMethodNotSupportedException e, HttpServletRequest request) {
        String msg = "不支持的请求方法 " + e.getMethod() + "，请使用 " + String.join("/", String.valueOf(e.getSupportedHttpMethods()));
        log.warn("请求方法不支持: {} {} -> {}", request.getMethod(), request.getRequestURI(), msg);
        return json(HttpStatus.METHOD_NOT_ALLOWED, msg);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Object> handleMediaType(HttpMediaTypeNotSupportedException e, HttpServletRequest request) {
        log.warn("媒体类型不支持: {} {} -> {}", request.getMethod(), request.getRequestURI(), e.getContentType());
        return json(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "不支持的 Content-Type：" + e.getContentType());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Object> handleNotFound(NoResourceFoundException e, HttpServletRequest request) {
        log.warn("资源不存在: {} {}", request.getMethod(), request.getRequestURI());
        return json(HttpStatus.NOT_FOUND, "请求的资源不存在");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Object> handleUploadTooLarge(MaxUploadSizeExceededException e, HttpServletRequest request) {
        log.warn("上传文件过大: {} {}", request.getMethod(), request.getRequestURI());
        return json(HttpStatus.PAYLOAD_TOO_LARGE, "文件超过大小限制");
    }

    // 外部依赖

    /**
     * 支付宝 SDK 异常单独识别：它是"下游不可用"，不该报成 500 让运维去翻服务端日志。
     */
    @ExceptionHandler(AlipayApiException.class)
    public ResponseEntity<Object> handleAlipay(AlipayApiException e, HttpServletRequest request) {
        log.error("支付宝接口异常: {} {} -> {}", request.getMethod(), request.getRequestURI(), e.getMessage());
        return json(HttpStatus.BAD_GATEWAY, "支付宝接口调用失败：" + safeMessage(e.getMessage()));
    }

    // 兜底

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleException(Exception e, HttpServletRequest request) {
        String ref = UUID.randomUUID().toString().substring(0, 8);
        log.error("未处理异常 ref={} : {} {}", ref, request.getMethod(), request.getRequestURI(), e);
        return json(HttpStatus.INTERNAL_SERVER_ERROR, SERVER_ERROR_MSG + "（ref: " + ref + "）");
    }

    private ResponseEntity<Object> json(HttpStatus status, String msg) {
        return ResponseEntity.status(status).body(Result.error(status.value(), msg));
    }

    private static boolean isAnonymous() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) return true;
        // 项目里 principal 是用户ID(Long)；匿名/内部 token 不是 Long，一律按未登录处理
        return !(auth.getPrincipal() instanceof Long);
    }

    private static String safeMessage(String raw) {
        if (raw == null || raw.isBlank()) return "未知原因";
        // 下游异常信息可能很长，截断避免刷屏
        return raw.length() > 200 ? raw.substring(0, 200) + "…" : raw;
    }
}
