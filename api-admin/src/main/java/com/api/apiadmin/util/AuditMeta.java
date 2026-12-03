package com.api.apiadmin.util;

import cn.hutool.core.util.StrUtil;
import jakarta.servlet.http.HttpServletRequest;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 审计记录的纯逻辑工具：模块推导、动作推导、参数脱敏、客户端 IP。
 *
 * <p>单独成类是为了让 {@code AuditLogFilter} 只负责组装，这些规则本身可被单测覆盖，
 * 且将来 Service 层想手工补记「变更前后的值」时也能复用同一套模块/动作口径。
 */
public final class AuditMeta {

    private AuditMeta() {
    }

    /** 请求参数快照最大长度：与 admin_audit_log.request_params 的 VARCHAR(2000) 对齐 */
    public static final int MAX_PARAMS_LENGTH = 2000;
    public static final int MAX_ERROR_LENGTH = 500;
    public static final int MAX_UA_LENGTH = 500;

    /**
     * 命中这些 key 的值一律打码，避免把密钥、口令、令牌写进审计表。
     * 大小写不敏感，JSON 与表单两种格式都要覆盖。
     */
    private static final Pattern SENSITIVE_JSON =
            Pattern.compile("(?i)\"(password|passwd|secretKey|secret|accessKey|privateKey|token|authorization|oldPassword|newPassword)\"\\s*:\\s*\"[^\"]*\"");
    private static final Pattern SENSITIVE_FORM =
            Pattern.compile("(?i)(password|passwd|secretKey|secret|accessKey|privateKey|token|authorization|oldPassword|newPassword)=([^&\\s]*)");

    private static final Map<String, String> MODULE_BY_PREFIX = new LinkedHashMap<>();

    static {
        MODULE_BY_PREFIX.put("/admin/gateway/config", "gateway");
        MODULE_BY_PREFIX.put("/api/blacklist", "blacklist");
        MODULE_BY_PREFIX.put("/apiInterface", "interface");
        MODULE_BY_PREFIX.put("/api/product", "product");
        MODULE_BY_PREFIX.put("/user/app", "app");
        MODULE_BY_PREFIX.put("/userInterfaceAuth", "quota");
        MODULE_BY_PREFIX.put("/orderInfo", "order");
        MODULE_BY_PREFIX.put("/payRecord", "pay");
        MODULE_BY_PREFIX.put("/userRecharge", "recharge");
        MODULE_BY_PREFIX.put("/api/callLog", "callLog");
        MODULE_BY_PREFIX.put("/api/file", "file");
        MODULE_BY_PREFIX.put("/agent/tools", "agent");
        MODULE_BY_PREFIX.put("/mq/replay", "mq");
        MODULE_BY_PREFIX.put("/invoke", "invoke");
        MODULE_BY_PREFIX.put("/sign", "sign");
        MODULE_BY_PREFIX.put("/alipay", "alipay");
        MODULE_BY_PREFIX.put("/auth", "auth");
        MODULE_BY_PREFIX.put("/user", "user");
    }

    /** 由请求路径推导业务模块；未命中返回 other。长前缀优先，避免 /user/app 被 /user 抢先匹配。 */
    public static String resolveModule(String uri) {
        if (StrUtil.isBlank(uri)) {
            return "other";
        }
        String path = uri.trim();
        String best = null;
        int bestLen = -1;
        for (Map.Entry<String, String> entry : MODULE_BY_PREFIX.entrySet()) {
            String prefix = entry.getKey();
            // 必须按路径边界匹配：裸 startsWith 会让 /userfoo 命中 /user
            if (path.equals(prefix) || path.startsWith(prefix + "/")) {
                if (prefix.length() > bestLen) {
                    best = entry.getValue();
                    bestLen = prefix.length();
                }
            }
        }
        return best == null ? "other" : best;
    }

    /** 已知模块列表，供管理端下拉使用（保持与映射表同源，避免前后端各写一份） */
    public static java.util.List<String> knownModules() {
        java.util.List<String> modules = new java.util.ArrayList<>(new java.util.LinkedHashSet<>(MODULE_BY_PREFIX.values()));
        modules.add("other");
        return modules;
    }

    /** HTTP 方法 → 业务动作 */
    public static String resolveAction(String httpMethod) {
        if (httpMethod == null) {
            return "EXECUTE";
        }
        switch (httpMethod.toUpperCase()) {
            case "POST":
                return "CREATE";
            case "PUT":
            case "PATCH":
                return "UPDATE";
            case "DELETE":
                return "DELETE";
            default:
                return "EXECUTE";
        }
    }

    /**
     * 脱敏 + 截断。先打码再截断，避免截断后半个密钥残留。
     * 返回 null 表示没有可记录的内容。
     */
    public static String maskParams(String raw) {
        if (StrUtil.isBlank(raw)) {
            return null;
        }
        String masked = SENSITIVE_JSON.matcher(raw)
                .replaceAll(matcher -> "\"" + matcher.group(1) + "\":\"***\"");
        masked = maskForm(masked);
        return truncate(masked, MAX_PARAMS_LENGTH);
    }

    private static String maskForm(String raw) {
        Matcher m = SENSITIVE_FORM.matcher(raw);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + "=***"));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    public static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        if (v.isEmpty()) {
            return null;
        }
        return v.length() <= max ? v : v.substring(0, max) + "...(truncated)";
    }

    /**
     * 客户端 IP：优先代理头的首段，回落到 remoteAddr。
     * 仅作辅助溯源用，不作为鉴权依据（代理头可伪造）。
     */
    public static String clientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (StrUtil.isNotBlank(xff)) {
            int comma = xff.indexOf(',');
            String first = comma > 0 ? xff.substring(0, comma) : xff;
            return truncate(first, 64);
        }
        String real = request.getHeader("X-Real-IP");
        if (StrUtil.isNotBlank(real)) {
            return truncate(real, 64);
        }
        return truncate(request.getRemoteAddr(), 64);
    }
}
