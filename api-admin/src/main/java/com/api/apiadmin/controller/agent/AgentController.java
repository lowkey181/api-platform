package com.api.apiadmin.controller.agent;

import com.api.apiadmin.service.agent.AgentService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.Map;
import java.util.List;
import java.time.LocalDate;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@RestController
@RequestMapping("/agent/tools")
public class AgentController {
    private final AgentService agentService;

    @Value("${security.internal.api-token:}")
    private String internalApiToken;

    public AgentController(AgentService agentService) {
        this.agentService = agentService;
    }

    @GetMapping("/call-logs")
    public ResponseEntity<?> callLogs(
            @RequestParam String startDate,
            @RequestParam String endDate,
            @RequestParam(required = false) Long interfaceId,
            HttpServletRequest request) {
        if (!validToken(request)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("code", 403, "message", "非法 Agent 调用来源"));
        }

        try {
            return ResponseEntity.ok(agentService.callLogs(startDate, endDate, interfaceId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest()
                    .body(Map.of("code", 400, "message", e.getMessage()));
        }
    }

    @GetMapping("/definitions")
    public ResponseEntity<?> definitions(HttpServletRequest request) {
        if (!validToken(request)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("code", 403, "message", "非法 Agent 调用来源"));
        }
        var authentication = org.springframework.security.core.context.SecurityContextHolder
                .getContext().getAuthentication();
        Long userId = authentication != null && authentication.getPrincipal() instanceof Long
                ? (Long) authentication.getPrincipal() : null;
        boolean admin = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        return ResponseEntity.ok(agentService.toolDefinitions(userId, admin));
    }

    @PostMapping("/invoke")
    public ResponseEntity<?> invoke(@RequestParam Integer interfaceId,
                                    @RequestBody(required = false) Map<String, Object> arguments,
                                    HttpServletRequest request) {
        if (!validToken(request)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("code", 403, "message", "非法 Agent 调用来源"));
        }
        return ResponseEntity.ok(agentService.invokeForAgent(
                interfaceId, arguments, request.getHeader("Authorization")));
    }

    private boolean validToken(HttpServletRequest request) {
        String requestToken = request.getHeader("X-Internal-Token");
        return internalApiToken != null && !internalApiToken.isBlank()
                && requestToken != null
                && MessageDigest.isEqual(internalApiToken.getBytes(StandardCharsets.UTF_8),
                        requestToken.getBytes(StandardCharsets.UTF_8));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/admin")
    public ResponseEntity<?> adminTools() {
        return ResponseEntity.ok(agentService.allToolDefinitions());
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/admin/call-logs")
    public ResponseEntity<?> adminToolCallLogs(
            @RequestParam Long interfaceId,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate) {
        String from = startDate == null || startDate.isBlank()
                ? LocalDate.now().minusDays(6).toString() : startDate;
        String to = endDate == null || endDate.isBlank()
                ? LocalDate.now().toString() : endDate;
        try {
            return ResponseEntity.ok(agentService.callLogs(from, to, interfaceId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest()
                    .body(Map.of("code", 400, "message", e.getMessage()));
        }
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/admin/{id}")
    public ResponseEntity<?> updateTool(@PathVariable Integer id, @RequestBody Map<String, Object> body) {
        try {
            return ResponseEntity.ok(agentService.updateTool(id, body));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest()
                    .body(Map.of("code", 400, "message", e.getMessage()));
        }
    }

    /**
     * 批量为"已开放但没填 Tool 名称"的接口生成名称。
     * 这些接口在 api-agent 侧会被 load_dynamic_tools 直接丢弃，Agent 永远看不到。
     */
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/admin/auto-name")
    public ResponseEntity<?> autoNameTools() {
        return ResponseEntity.ok(agentService.autoNameTools());
    }
}
