package com.api.apiadmin.service.agent;

import com.api.apiadmin.entity.ApiCallLog;
import com.api.apiadmin.mapper.ApiCallLogMapper;
import com.api.apiadmin.entity.ApiInterface;
import com.api.apiadmin.mapper.ApiInterfaceMapper;
import com.api.apiadmin.service.AppService;
import com.api.apiadmin.service.UserInterfaceAuthService;
import com.api.apiadmin.entity.App;
import com.api.apiadmin.config.Result;
import com.api.apiadmin.controller.SignController;
import com.api.apiadmin.util.ExternalUrlValidator;
import com.api.apiadmin.util.AuditMeta;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.security.core.context.SecurityContextHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class AgentService {
    private static final Logger log = LoggerFactory.getLogger(AgentService.class);

    /** Tool 名称需符合 LLM function-calling 的标识符约束，同时留出重名后缀空间。 */
    private static final Pattern TOOL_NAME_PATTERN = Pattern.compile("^[A-Za-z][A-Za-z0-9_]{0,63}$");
    /** api-agent 内置的静态工具名，动态 Tool 不能占用。 */
    private static final Set<String> RESERVED_TOOL_NAMES = Set.of("web_search", "call_demo_api", "query_call_logs");
    /** 生成建议名时从路径中忽略的网关前缀段。 */
    private static final Set<String> URL_PREFIX_SEGMENTS = Set.of("api", "free_api", "gateway");

    private final ApiCallLogMapper apiCallLogMapper;
    private final ApiInterfaceMapper apiInterfaceMapper;
    private final UserInterfaceAuthService userInterfaceAuthService;
    private final AppService appService;
    private final RestTemplate restTemplate;

    @Value("${api.gateway.agent-backend-url:http://localhost:9003}")
    private String agentBackendUrl;
    @Value("${api.gateway.url:http://localhost:8090}")
    private String gatewayUrl;

    public AgentService(ApiCallLogMapper apiCallLogMapper, ApiInterfaceMapper apiInterfaceMapper,
                        UserInterfaceAuthService userInterfaceAuthService, AppService appService,
                        RestTemplate restTemplate) {
        this.apiCallLogMapper = apiCallLogMapper;
        this.apiInterfaceMapper = apiInterfaceMapper;
        this.userInterfaceAuthService = userInterfaceAuthService;
        this.appService = appService;
        this.restTemplate = restTemplate;
    }

    public Map<String, Object> callLogs(String startDate, String endDate, Long interfaceId) {
        LocalDateTime start = parseStart(startDate);
        LocalDateTime end = parseEnd(endDate);
        if (start.isAfter(end)) {
            throw new IllegalArgumentException("startDate 不能晚于 endDate");
        }

        LambdaQueryWrapper<ApiCallLog> wrapper = new LambdaQueryWrapper<ApiCallLog>()
                .select(ApiCallLog::getInterfaceId, ApiCallLog::getUseTime,
                        ApiCallLog::getStatus, ApiCallLog::getErrorMsg,
                        ApiCallLog::getCreateTime)
                .ge(ApiCallLog::getCreateTime, start)
                .le(ApiCallLog::getCreateTime, end)
                .eq(interfaceId != null, ApiCallLog::getInterfaceId, interfaceId)
                .orderByDesc(ApiCallLog::getCreateTime)
                .last("LIMIT 5000");

        List<ApiCallLog> logs = apiCallLogMapper.selectList(wrapper);
        int failed = (int) logs.stream().filter(log -> !isSuccess(log)).count();
        long totalUseTime = logs.stream()
                .map(ApiCallLog::getUseTime)
                .filter(value -> value != null)
                .mapToLong(Long::longValue)
                .sum();

        Map<Long, List<ApiCallLog>> grouped = new LinkedHashMap<>();
        logs.forEach(log -> grouped
                .computeIfAbsent(log.getInterfaceId(), ignored -> new ArrayList<>())
                .add(log));

        List<Map<String, Object>> byInterface = grouped.entrySet().stream()
                .map(entry -> summarizeInterface(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparingDouble(
                        item -> -((Number) item.get("failureRate")).doubleValue()))
                .toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("startDate", start.toString());
        result.put("endDate", end.toString());
        result.put("limited", logs.size() >= 5000);
        result.put("totalCalls", logs.size());
        result.put("failedCalls", failed);
        result.put("successCalls", logs.size() - failed);
        result.put("failureRate", rate(failed, logs.size()));
        result.put("averageUseTimeMs", average(totalUseTime, logs.size()));
        result.put("byInterface", byInterface);
        return result;
    }

    public List<Map<String, Object>> toolDefinitions() {
        return toolDefinitions(null, true);
    }

    public List<Map<String, Object>> toolDefinitions(Long userId, boolean admin) {
        List<ApiInterface> interfaces = apiInterfaceMapper.selectList(new LambdaQueryWrapper<ApiInterface>()
                .eq(ApiInterface::getAgentEnabled, 1)
                .eq(ApiInterface::getStatus, 1));
        if (!admin && userId == null) return List.of();
        if (!admin) {
            interfaces = interfaces.stream()
                    .filter(item -> hasActiveAuthorization(userId, item.getId().longValue()))
                    .toList();
        }
        List<Map<String, Object>> definitions = toToolDefinitions(interfaces);
        if (!admin) {
            // 源站地址不对最终用户暴露：调用一律走平台代理（interfaceId），避免直调源站绕过计费。
            definitions.forEach(definition -> definition.remove("externalUrl"));
        }
        return definitions;
    }

    private boolean hasActiveAuthorization(Long userId, Long interfaceId) {
        var authorization = userInterfaceAuthService.getUserInterfaceAuth(userId, interfaceId);
        if (authorization == null || !Integer.valueOf(1).equals(authorization.getStatus())) return false;
        if (authorization.getExpireTime() != null && authorization.getExpireTime().isBefore(LocalDateTime.now())) return false;
        return authorization.getMaxCallCount() == null || authorization.getMaxCallCount() == -1
                || authorization.getUsedCallCount() == null
                || authorization.getUsedCallCount() < authorization.getMaxCallCount();
    }

    /*
     * 保留无参版本，供内部调用和已有代码兼容；AgentController 会使用带用户上下文的版本。
     */
    public List<Map<String, Object>> legacyToolDefinitions() {
        return toToolDefinitions(apiInterfaceMapper.selectList(new LambdaQueryWrapper<ApiInterface>()
                        .eq(ApiInterface::getAgentEnabled, 1)
                        .eq(ApiInterface::getStatus, 1)));
    }

    public List<Map<String, Object>> allToolDefinitions() {
        return toToolDefinitions(apiInterfaceMapper.selectList(new LambdaQueryWrapper<ApiInterface>()
                .eq(ApiInterface::getStatus, 1)), true);
    }

    private List<Map<String, Object>> toToolDefinitions(List<ApiInterface> interfaces) {
        return toToolDefinitions(interfaces, false);
    }

    private List<Map<String, Object>> toToolDefinitions(List<ApiInterface> interfaces, boolean includeUnnamed) {
        return interfaces
                .stream()
                .filter(item -> includeUnnamed || (item.getToolName() != null && !item.getToolName().isBlank()))
                .map(item -> {
                    Map<String, Object> definition = new LinkedHashMap<>();
                    definition.put("name", item.getToolName());
                    definition.put("agentEnabled", item.getAgentEnabled() != null && item.getAgentEnabled() == 1);
                    definition.put("description", item.getToolDescription() == null
                            ? item.getDescription() : item.getToolDescription());
                    definition.put("interfaceId", item.getId());
                    // 管理端需要据此判断"这一行到底是哪个接口"，toolName 为空时不能只显示一个 ID
                    definition.put("interfaceName", item.getName());
                    definition.put("interfaceDescription", item.getDescription());
                    definition.put("url", item.getUrl());
                    definition.put("method", item.getMethod());
                    definition.put("urlType", item.getUrlType() == null ? 1 : item.getUrlType());
                    definition.put("externalUrl", item.getExternalUrl());
                    definition.put("riskLevel", item.getRiskLevel() == null ? 0 : item.getRiskLevel());
                    definition.put("needApproval", item.getNeedApproval() != null && item.getNeedApproval() == 1);
                    definition.put("inputSchema", item.getInputSchema());
                    // toolName 为空时给管理端一个可直接采用的建议名（仅展示，未落库）
                    definition.put("suggestedName", suggestToolName(item, Set.of()));
                    return definition;
                })
                .toList();
    }

    public Map<String, Object> updateTool(Integer id, Map<String, Object> body) {
        ApiInterface item = apiInterfaceMapper.selectById(id);
        if (item == null) {
            throw new IllegalArgumentException("接口不存在");
        }

        // 先在内存里算出目标状态，校验通过后再落库，避免"校验失败但已经写坏一半"
        String targetName = item.getToolName();
        if (body.containsKey("toolName")) {
            targetName = body.get("toolName") == null ? null : String.valueOf(body.get("toolName")).trim();
            if (targetName != null && targetName.isEmpty()) targetName = null;
        }
        Integer targetAgentEnabled = item.getAgentEnabled();
        if (body.containsKey("agentEnabled")) {
            targetAgentEnabled = intField(body, "agentEnabled");
        }

        boolean enabled = targetAgentEnabled != null && targetAgentEnabled == 1;
        if (targetName == null && enabled) {
            throw new IllegalArgumentException("开放给 Agent 前必须填写 Tool 名称");
        }
        if (targetName != null) {
            if (!TOOL_NAME_PATTERN.matcher(targetName).matches()) {
                throw new IllegalArgumentException("Tool 名称只能由字母、数字、下划线组成，且以字母开头（不超过 64 字符）");
            }
            if (RESERVED_TOOL_NAMES.contains(targetName)) {
                throw new IllegalArgumentException("「" + targetName + "」是 Agent 内置工具名，请换一个");
            }
            ApiInterface conflict = apiInterfaceMapper.selectOne(new LambdaQueryWrapper<ApiInterface>()
                    .eq(ApiInterface::getToolName, targetName)
                    .ne(ApiInterface::getId, id)
                    .last("LIMIT 1"));
            if (conflict != null) {
                throw new IllegalArgumentException("Tool 名称「" + targetName + "」已被接口 #"
                        + conflict.getId() + "（" + conflict.getName() + "）占用");
            }
        }

        // 用 UpdateWrapper 显式 set：MyBatis-Plus 默认策略会跳过 null 字段，
        // 直接 updateById 时"清空 Tool 名称"这类操作会静默失效。
        LambdaUpdateWrapper<ApiInterface> update = new LambdaUpdateWrapper<ApiInterface>()
                .eq(ApiInterface::getId, id);
        boolean hasChange = false;
        if (body.containsKey("toolName")) {
            update.set(ApiInterface::getToolName, targetName);
            hasChange = true;
        }
        if (body.containsKey("agentEnabled")) {
            update.set(ApiInterface::getAgentEnabled, targetAgentEnabled);
            hasChange = true;
        }
        if (body.containsKey("needApproval")) {
            update.set(ApiInterface::getNeedApproval, intField(body, "needApproval"));
            hasChange = true;
        }
        if (body.containsKey("riskLevel")) {
            update.set(ApiInterface::getRiskLevel, intField(body, "riskLevel"));
            hasChange = true;
        }
        if (body.containsKey("toolDescription")) {
            update.set(ApiInterface::getToolDescription, strField(body, "toolDescription"));
            hasChange = true;
        }
        if (body.containsKey("inputSchema")) {
            update.set(ApiInterface::getInputSchema, strField(body, "inputSchema"));
            hasChange = true;
        }
        if (hasChange) {
            apiInterfaceMapper.update(null, update);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("id", id);
        result.put("toolName", targetName);
        result.put("agentEnabled", enabled);
        return result;
    }

    /** 管理端 JSON 数字可能是字符串形态（如 "1"），宽容解析；非法直接 400。 */
    private static int intField(Map<String, Object> body, String field) {
        Object value = body.get(field);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        throw new IllegalArgumentException("字段 " + field + " 必须为数字");
    }

    private static String strField(Map<String, Object> body, String field) {
        Object value = body.get(field);
        return value == null ? null : String.valueOf(value);
    }

    /**
     * 为已开放但未配置工具名称的接口生成唯一名称，使 Agent 可以加载这些接口。
     */
    public Map<String, Object> autoNameTools() {
        List<ApiInterface> interfaces = apiInterfaceMapper.selectList(new LambdaQueryWrapper<ApiInterface>()
                .eq(ApiInterface::getAgentEnabled, 1)
                .eq(ApiInterface::getStatus, 1));

        Set<String> taken = new HashSet<>(RESERVED_TOOL_NAMES);
        interfaces.stream()
                .map(ApiInterface::getToolName)
                .filter(name -> name != null && !name.isBlank())
                .map(String::trim)
                .forEach(taken::add);

        List<Map<String, Object>> items = new ArrayList<>();
        for (ApiInterface item : interfaces) {
            if (item.getToolName() != null && !item.getToolName().isBlank()) continue;
            String suggested = suggestToolName(item, taken);
            taken.add(suggested);
            apiInterfaceMapper.update(null, new LambdaUpdateWrapper<ApiInterface>()
                    .eq(ApiInterface::getId, item.getId())
                    .set(ApiInterface::getToolName, suggested));

            Map<String, Object> assignment = new LinkedHashMap<>();
            assignment.put("interfaceId", item.getId());
            assignment.put("interfaceName", item.getName());
            assignment.put("url", item.getUrl());
            assignment.put("toolName", suggested);
            items.add(assignment);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", items.size());
        result.put("items", items);
        return result;
    }

    /**
     * 生成一个合法且未被占用的 Tool 名称。
     * 优先用接口名称里的 ASCII 部分，中文名取不到时退化为接口路径（去掉 api/free-api 等前缀）。
     */
    String suggestToolName(ApiInterface item, Set<String> taken) {
        String base = slugFromText(item.getName());
        if (base.isBlank()) base = slugFromUrl(item.getUrl());
        if (base.isBlank()) base = item.getId() == null ? "tool" : "tool_" + item.getId();

        String candidate = base.length() > 60 ? base.substring(0, 60) : base;
        if (!Character.isLetter(candidate.charAt(0))) candidate = "t" + candidate;

        String unique = candidate;
        int suffix = 2;
        while (taken.contains(unique)) {
            String tail = "_" + suffix++;
            unique = (candidate.length() + tail.length() > 64
                    ? candidate.substring(0, 64 - tail.length()) : candidate) + tail;
        }
        return unique;
    }

    /** 把任意文本压成 [a-z0-9_] 片段，中文等非 ASCII 字符会被丢弃。 */
    private String slugFromText(String text) {
        if (text == null || text.isBlank()) return "";
        String spaced = text.replaceAll("([a-z0-9])([A-Z])", "$1_$2");
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < spaced.length(); i++) {
            char ch = spaced.charAt(i);
            builder.append(ch < 128 && Character.isLetterOrDigit(ch)
                    ? Character.toLowerCase(ch) : '_');
        }
        return collapse(builder.toString());
    }

    /** 从接口路径推导名称：/api/weather/query → weather_query（忽略网关前缀段）。 */
    private String slugFromUrl(String url) {
        if (url == null || url.isBlank()) return "";
        String path = url;
        int schemeIndex = path.indexOf("://");
        if (schemeIndex >= 0) {
            int slashIndex = path.indexOf('/', schemeIndex + 3);
            path = slashIndex < 0 ? "" : path.substring(slashIndex);
        }
        int queryIndex = path.indexOf('?');
        if (queryIndex >= 0) path = path.substring(0, queryIndex);

        List<String> segments = new ArrayList<>();
        for (String segment : path.split("/")) {
            String cleaned = slugFromText(segment);
            if (cleaned.isBlank()) continue;
            if (segments.isEmpty() && URL_PREFIX_SEGMENTS.contains(cleaned)) continue;
            segments.add(cleaned);
        }
        return String.join("_", segments);
    }

    /** 合并连续下划线并去掉首尾下划线。 */
    private String collapse(String value) {
        return value.replaceAll("_+", "_").replaceAll("^_+|_+$", "");
    }

    public Map<String, Object> invokeForAgent(Integer interfaceId, Map<String, Object> arguments,
                                               String authorization) {
        ApiInterface apiInterface = apiInterfaceMapper.selectById(interfaceId);
        if (apiInterface == null || !Integer.valueOf(1).equals(apiInterface.getStatus())) {
            return Map.of("status", 404, "message", "接口不存在或未上架");
        }

        var authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean admin = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        boolean external = Integer.valueOf(2).equals(apiInterface.getUrlType());
        boolean directCall = external || admin;
        long callStartedAt = System.currentTimeMillis();
        String callAccessKey = null;
        boolean callLogWritten = false;
        // 内部令牌直调可能无认证（匿名 principal 为字符串），直接强转会 500；无身份按未登录处理。
        Long userId = authentication != null && authentication.getPrincipal() instanceof Long
                ? (Long) authentication.getPrincipal() : null;

        // 管理员只对内部接口拥有平台级直调能力；外部接口仍必须有购买/授权记录。
        // 外部接口由本服务直连，必须先扣减并校验用户授权；内部普通用户交给网关统一校验，避免重复扣次数。
        if (external) {
            Result<?> permission = userInterfaceAuthService.callApi(userId, interfaceId.longValue());
            if (permission.getCode() != 200) {
                return Map.of("status", 403, "message", permission.getMsg());
            }
        }

        try {
            // 服务端代签需要 secretKey 明文，走 WithSecret 版本（getByUserId 已脱敏）
            App app = appService.getByUserIdWithSecret(userId).stream()
                    .filter(item -> Integer.valueOf(1).equals(item.getStatus()))
                    .findFirst().orElse(null);
            if (app == null && (!admin || external)) {
                return Map.of("status", 400, "message", "当前用户没有可用应用");
            }
            callAccessKey = app == null ? "ADMIN" : app.getAccessKey();

            String timestamp = String.valueOf(System.currentTimeMillis());
            // nonce 用完整 32 位随机串：8 字符仅 32bit 熵，并发稍高即生日碰撞致合法请求被判重放。
            String nonce = java.util.UUID.randomUUID().toString().replace("-", "");
            Map<String, String> signParams = new java.util.TreeMap<>();
            if (app != null) signParams.put("accessKey", app.getAccessKey());
            signParams.put("timestamp", timestamp);
            signParams.put("nonce", nonce);
            String sign = app == null ? null : SignController.sign(signParams, app.getSecretKey());

            String targetUrl;
            if (external) {
                targetUrl = apiInterface.getExternalUrl() == null || apiInterface.getExternalUrl().isBlank()
                        ? apiInterface.getUrl() : apiInterface.getExternalUrl();
            } else {
                targetUrl = (admin ? agentBackendUrl : gatewayUrl + "/api") + apiInterface.getUrl();
            }
            // 直调外部不受网关 EgressGuard 约束，运行时复检一次（防 DNS 重绑定到内网）。
            if (external) {
                String egressError = ExternalUrlValidator.validateRuntime(targetUrl);
                if (egressError != null) {
                    log.warn("Agent 出网目标被拒绝: interfaceId={}, 原因={}", interfaceId, egressError);
                    return Map.of("status", 403, "message", "出网目标不被允许");
                }
            }
            HttpHeaders headers = new HttpHeaders();
            headers.set("Authorization", authorization);
            if (app != null && (!external || !admin)) {
                headers.set("accessKey", app.getAccessKey());
                headers.set("sign", sign);
                headers.set("timestamp", timestamp);
                headers.set("nonce", nonce);
            }
            HttpEntity<?> entity = new HttpEntity<>(arguments == null ? Map.of() : arguments, headers);
            HttpMethod method = "GET".equalsIgnoreCase(apiInterface.getMethod()) ? HttpMethod.GET : HttpMethod.POST;
            if (method == HttpMethod.GET && arguments != null && !arguments.isEmpty()) {
                UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(targetUrl);
                arguments.forEach((key, value) -> builder.queryParam(key, value));
                targetUrl = builder.toUriString();
            }
            ResponseEntity<String> response = restTemplate.exchange(targetUrl, method, entity, String.class);
            if (directCall) {
                saveAgentCallLog(userId, interfaceId, callAccessKey, arguments, response.getBody(),
                        response.getStatusCode().value(), System.currentTimeMillis() - callStartedAt, null);
                callLogWritten = true;
            }
            // 外部直调上游 5xx：本地扣的配额返还（内部接口由网关统一返还）。
            if (external && response.getStatusCode().is5xxServerError()) {
                userInterfaceAuthService.refundCall(userId, interfaceId.longValue());
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", response.getStatusCode().value());
            result.put("data", response.getBody());
            return result;
        } catch (Exception error) {
            log.warn("Agent 接口调用失败: interfaceId={}, exception={}", interfaceId,
                    error.getClass().getSimpleName());
            if (directCall && !callLogWritten) {
                saveAgentCallLog(userId, interfaceId, callAccessKey, arguments, null, 0,
                        System.currentTimeMillis() - callStartedAt, error.getMessage());
            }
            // 外部直调异常：本地扣的配额返还（refundCall 自带空值守卫）。
            if (external) {
                userInterfaceAuthService.refundCall(userId, interfaceId.longValue());
            }
            return Map.of("status", 502, "message", "接口调用失败，请稍后重试");
        }
    }

    /** 管理员直连内部 Agent 后端和所有外部 Agent 调用都绕过网关，需要在此补记调用日志。 */
    private void saveAgentCallLog(Long userId, Integer interfaceId, String accessKey,
                                  Map<String, Object> arguments, String responseBody,
                                  Integer httpStatus, long useTime, String error) {
        try {
            ApiCallLog callLog = new ApiCallLog();
            callLog.setUserId(userId);
            callLog.setInterfaceId(interfaceId == null ? null : interfaceId.longValue());
            callLog.setAccessKey(AuditMeta.truncate(accessKey, 64));
            callLog.setRequestParams(AuditMeta.maskParams(
                    arguments == null ? null : cn.hutool.json.JSONUtil.toJsonStr(arguments)));
            callLog.setResponseResult(AuditMeta.maskParams(responseBody));
            callLog.setHttpStatusCode(httpStatus);
            callLog.setStatus(error == null && httpStatus != null && httpStatus >= 200 && httpStatus < 300 ? 1 : 0);
            callLog.setErrorMsg(AuditMeta.truncate(error, 1000));
            callLog.setUseTime(Math.max(0, useTime));
            callLog.setCreateTime(LocalDateTime.now());
            apiCallLogMapper.insert(callLog);
        } catch (Exception e) {
            log.error("Agent 调用日志入库失败，interfaceId={}", interfaceId, e);
        }
    }

    private Map<String, Object> summarizeInterface(Long interfaceId, List<ApiCallLog> logs) {
        int failed = (int) logs.stream().filter(log -> !isSuccess(log)).count();
        long totalUseTime = logs.stream()
                .map(ApiCallLog::getUseTime)
                .filter(value -> value != null)
                .mapToLong(Long::longValue)
                .sum();
        List<String> errors = logs.stream()
                .map(ApiCallLog::getErrorMsg)
                .filter(value -> value != null && !value.isBlank())
                .distinct()
                .limit(5)
                .toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("interfaceId", interfaceId);
        ApiInterface apiInterface = interfaceId == null ? null : apiInterfaceMapper.selectById(interfaceId);
        if (apiInterface != null) {
            result.put("interfaceName", apiInterface.getName());
            result.put("url", apiInterface.getUrl());
        }
        result.put("totalCalls", logs.size());
        result.put("failedCalls", failed);
        result.put("successCalls", logs.size() - failed);
        result.put("failureRate", rate(failed, logs.size()));
        result.put("averageUseTimeMs", average(totalUseTime, logs.size()));
        result.put("sampleErrors", errors);
        return result;
    }

    private boolean isSuccess(ApiCallLog log) {
        return Integer.valueOf(1).equals(log.getStatus());
    }

    private double rate(int numerator, int denominator) {
        return denominator == 0 ? 0D : Math.round(numerator * 10000D / denominator) / 100D;
    }

    private long average(long total, int count) {
        return count == 0 ? 0L : total / count;
    }

    private LocalDateTime parseStart(String value) {
        return parse(value, false);
    }

    private LocalDateTime parseEnd(String value) {
        return parse(value, true);
    }

    private LocalDateTime parse(String value, boolean endOfDay) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("startDate 和 endDate 不能为空");
        }
        try {
            return LocalDateTime.parse(value, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        } catch (DateTimeParseException ignored) {
            try {
                LocalDate date = LocalDate.parse(value, DateTimeFormatter.ISO_LOCAL_DATE);
                return endOfDay ? date.atTime(23, 59, 59) : date.atStartOfDay();
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("日期格式应为 yyyy-MM-dd 或 yyyy-MM-ddTHH:mm:ss");
            }
        }
    }
}
