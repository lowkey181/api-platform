package com.api.apiadmin.config;

import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;
import java.util.Objects;
import java.time.Duration;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Resource
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Resource
    private AuditLogFilter auditLogFilter;

    @Value("${agent.http.connect-timeout-ms:3000}")
    private int agentConnectTimeoutMs;

    @Value("${agent.http.read-timeout-ms:15000}")
    private int agentReadTimeoutMs;

    /**
     * 前端可信来源：默认本地 Vite（:3000），生产通过 CORS_ALLOWED_ORIGINS 配置。
     * 禁止 "*" + allowCredentials(true) 组合（会反射任意 Origin 带凭证）。
     */
    @Value("${app.cors.allowed-origins:http://localhost:3000}")
    private List<String> allowedOrigins;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/user/login").permitAll()
                        .requestMatchers("/auth/**").permitAll()
                        .requestMatchers("/alipay/**").permitAll()
                        .requestMatchers("/user/register").permitAll()
                        .requestMatchers("/userInterfaceAuth/callApi").permitAll()
                        .requestMatchers("/public/**").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                        .requestMatchers("/v3/api-docs/**").permitAll()
                        .requestMatchers("/swagger-ui/**").permitAll()
                        .requestMatchers("/doc.html").permitAll()
                        .requestMatchers("/webjars/**").permitAll()
                        .anyRequest().authenticated()
                );

        // 添加JWT过滤器
        http.addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        // 操作审计：必须排在 JWT 之后，否则 SecurityContext 还没有 principal，记不到操作人
        http.addFilterAfter(auditLogFilter, JwtAuthenticationFilter.class);

        return http.build();
    }

    // 密码加密
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * 关掉 Boot 对 AuditLogFilter 的自动注册。
     *
     * <p>Spring Boot 会把任何 {@code Filter} 类型的 bean 直接注册到 Servlet 容器，
     * 而本过滤器又通过 {@code addFilterAfter} 挂进了 Spring Security 链 —— 两边都注册
     * 会导致同一次请求写两条审计记录。这里显式禁用容器侧的注册，只保留 Security 链里那一次。
     */
    @Bean
    public FilterRegistrationBean<AuditLogFilter> auditLogFilterRegistration(AuditLogFilter filter) {
        FilterRegistrationBean<AuditLogFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        if (allowedOrigins.stream().filter(Objects::nonNull).map(String::trim).anyMatch("*"::equals)) {
            throw new IllegalStateException("CORS_ALLOWED_ORIGINS 不允许使用 *；携带凭据时必须配置明确来源");
        }
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(allowedOrigins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Cache-Control", "X-Requested-With"));
        configuration.setExposedHeaders(List.of("Authorization", "Content-Disposition"));
        configuration.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    @Bean
    public RestTemplate restTemplate(RestTemplateBuilder builder) {
        return builder
                .connectTimeout(Duration.ofMillis(agentConnectTimeoutMs))
                .readTimeout(Duration.ofMillis(agentReadTimeoutMs))
                .build();
    }
}
