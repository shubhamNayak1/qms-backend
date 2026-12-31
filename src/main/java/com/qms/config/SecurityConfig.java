package com.qms.config;

import com.qms.security.JwtAuthEntryPoint;
import com.qms.security.JwtAuthenticationFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.security.access.expression.method.DefaultMethodSecurityExpressionHandler;
import org.springframework.security.access.expression.method.MethodSecurityExpressionHandler;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)  // enables @PreAuthorize on controllers
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final JwtAuthEntryPoint jwtAuthEntryPoint;
    private final UserDetailsService userDetailsService;
    private final com.qms.security.esign.SignatureGrantStore signatureGrantStore;

    /**
     * The roles in use stand above the older names many access rules were written with,
     * so Head QA may do what a "QA manager" or "training manager" may, and an HOD what a department head may.
     */
    @Bean
    static RoleHierarchy roleHierarchy() {
        var h = new RoleHierarchyImpl();
        h.setHierarchy(String.join("\n", java.util.stream.Stream.concat(
                java.util.stream.Stream.of("QA_MANAGER", "TRAINING_MANAGER", "HR", "HR_MANAGER", "MANAGER",
                        "TRAINER", "COORDINATOR", "DEPT_HEAD", "AUDITOR").map(r -> "ROLE_QA_HEAD > ROLE_" + r),
                java.util.stream.Stream.of("ROLE_HOD > ROLE_DEPT_HEAD")).toList()));
        return h;
    }

    @Bean
    static MethodSecurityExpressionHandler methodSecurityExpressionHandler(RoleHierarchy hierarchy) {
        var handler = new DefaultMethodSecurityExpressionHandler();
        handler.setRoleHierarchy(hierarchy);
        return handler;
    }

    private static final String[] PUBLIC_URLS = {
            // Auth endpoints that do NOT require a token
            "/api/v1/auth/login",
            "/api/v1/auth/refresh",
            "/api/v1/auth/logout",
            "/api/v1/auth/forgot-password",
            "/api/v1/auth/reset-password",
            // Phase 4 Stage 9B — tiny pre-auth read of UI-shaped settings
            // (min username length, …). Shape is admin-gated by the
            // separate /api/v1/admin/security-settings GET; this is just
            // the scalars the login + forgot-password forms need.
            "/api/v1/admin/security-settings/public",
            // The product name and the products that are on, for the sign-in page
            "/api/v1/system/product",
            // Swagger / OpenAPI docs
            "/api-docs/**",
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/swagger-ui.html",
            // Health probe used by Render / load-balancers
            "/actuator/health"
    };

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            // Disable CSRF - stateless JWT doesn't need it
            .csrf(AbstractHttpConfigurer::disable)

            // CORS handled by CorsConfig bean
            .cors(cors -> cors.configure(http))

            // Return 401 JSON instead of redirect for unauthenticated requests
            .exceptionHandling(ex -> ex
                    .authenticationEntryPoint(jwtAuthEntryPoint))

            // Stateless sessions - JWT handles auth state
            .sessionManagement(session -> session
                    .sessionCreationPolicy(SessionCreationPolicy.STATELESS))

            // Endpoint authorization rules
            .authorizeHttpRequests(auth -> auth
                    .requestMatchers(PUBLIC_URLS).permitAll()
                    .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()

                    // Admin settings — individual endpoints are guarded by @PreAuthorize
                    .requestMatchers("/api/v1/admin/**").authenticated()

                    // User management — individual endpoints guarded by @PreAuthorize
                    .requestMatchers("/api/v1/users/**").authenticated()

                    // ── Module-level access ──────────────────────────────────
                    // V18 deprecated the flat per-module roles (QA_MANAGER, QA_OFFICER,
                    // AUDITOR, HOD). Authorisation is now enforced inside each controller
                    // via @PreAuthorize and inside QmsWorkflowEngine via positional
                    // checks (OrgSecurityService). Keeping path-level role matchers
                    // here would block new users — who only carry EMPLOYEE — from
                    // ever reaching audit / reports / dms endpoints. Instead we
                    // require simple authentication and let the per-endpoint guard
                    // decide.
                    .requestMatchers("/api/v1/audit/**").authenticated()
                    .requestMatchers("/api/v1/qms/**").authenticated()
                    .requestMatchers("/api/v1/dms/**").authenticated()
                    .requestMatchers("/api/v1/lms/**").authenticated()
                    .requestMatchers("/api/v1/reports/**").authenticated()
                    .requestMatchers("/api/v1/org/**").authenticated()
                    .requestMatchers("/api/v1/licenses/**").authenticated()
                    .requestMatchers("/api/v1/notifications/**").authenticated()

                    // All other requests must be authenticated
                    .anyRequest().authenticated()
            )

            // Register JWT filter before Spring's username/password filter
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
            // 21 CFR Part 11: every change must carry a fresh e-signature token
            .addFilterAfter(new com.qms.security.esign.SignatureGateFilter(signatureGrantStore),
                    JwtAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public DaoAuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder());
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(
            AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }
}
