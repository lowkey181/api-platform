package com.api.apigateway.utils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 脱敏凭据并限制写入调用日志的内容长度。 */
public final class CallLogSanitizer {
    private static final int MAX_LENGTH = 10_000;
    private static final Pattern JSON_SECRET = Pattern.compile(
            "(?i)(\\\"(?:password|passwd|secret(?:key)?|accesskey|privatekey|token|authorization)\\\"\\s*:\\s*)(\\\"(?:\\\\.|[^\\\"])*\\\"|[^,}\\s]+)");
    private static final Pattern FORM_SECRET = Pattern.compile(
            "(?i)(password|passwd|secretkey|secret|accesskey|privatekey|token|authorization)=([^&\\s]*)");

    private CallLogSanitizer() {
    }

    public static String sanitize(String value) {
        if (value == null || value.isBlank()) return null;
        Matcher json = JSON_SECRET.matcher(value);
        String masked = json.replaceAll("$1\\\"***\\\"");
        Matcher form = FORM_SECRET.matcher(masked);
        masked = form.replaceAll("$1=***");
        if (masked.length() > MAX_LENGTH) {
            return masked.substring(0, MAX_LENGTH) + "...(truncated)";
        }
        return masked;
    }
}
