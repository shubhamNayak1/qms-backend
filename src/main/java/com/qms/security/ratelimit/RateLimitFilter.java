package com.qms.security.ratelimit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qms.common.response.ApiResponse;
import com.qms.security.JwtTokenProvider;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Block #24 — rate limits on abuse-prone endpoints, per IP (signatures: per user).
 *
 * In-memory per-IP buckets. Single JVM; horizontal scaling will need a
 * shared store (Redis) later. For a one-instance Render deployment this
 * stops password-spray and brute-force cold, which is what this block
 * ships. 429 responses are a JSON envelope matching the rest of the API.
 */
@Slf4j
@Component
@Order(1)
@RequiredArgsConstructor
public class RateLimitFilter extends OncePerRequestFilter {

    private final ObjectMapper     mapper;
    private final JwtTokenProvider jwt;

    // Rule set: (path prefix, method, capacity, refill-per-minute).
    private List<Rule> rules;

    @Value("${security.rate-limit.login-per-min:10}")      private long loginRpm;
    @Value("${security.rate-limit.esign-per-min:20}")      private long esignRpm;
    @Value("${security.rate-limit.forgot-per-min:5}")      private long forgotRpm;
    @Value("${security.rate-limit.reset-per-min:10}")      private long resetRpm;
    @Value("${security.rate-limit.search-per-min:60}")     private long searchRpm;

    private final Map<String, TokenBucket> buckets = new ConcurrentHashMap<>();

    @Override
    protected void initFilterBean() {
        this.rules = List.of(
                new Rule("/api/v1/auth/login",            "POST", loginRpm),
                new Rule("/api/v1/auth/captcha",          "POST", loginRpm * 3),
                new Rule("/api/v1/auth/forgot-password",  "POST", forgotRpm),
                new Rule("/api/v1/auth/reset-password",   "POST", resetRpm),
                new Rule("/api/v1/auth/e-sign",           "POST", esignRpm, true),
                new Rule("/api/v1/dms/search",            "GET",  searchRpm),
                new Rule("/api/v1/audit/search",          "POST", searchRpm)
        );
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        Rule r = match(req);
        if (r == null) { chain.doFilter(req, res); return; }

        // Signatures are counted per signed-in user: a whole office can share one IP.
        String ip = clientIp(req);
        String who = r.perUser ? signedInUser(req).orElse(ip) : ip;
        TokenBucket bucket = buckets.computeIfAbsent(
                r.key(who),
                k -> new TokenBucket(r.rpm, r.rpm, 60_000L));
        if (bucket.tryConsume()) {
            chain.doFilter(req, res);
            return;
        }
        log.warn("Rate limit tripped: caller={} path={}", who, req.getRequestURI());
        res.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setHeader("Retry-After", "60");
        mapper.writeValue(res.getOutputStream(),
                ApiResponse.builder()
                        .success(false)
                        .message("Too many requests. Please slow down.")
                        .build());
    }

    private Rule match(HttpServletRequest req) {
        String path   = req.getRequestURI();
        String method = req.getMethod();
        for (Rule r : rules) {
            if (r.method.equalsIgnoreCase(method) && path.startsWith(r.pathPrefix)) return r;
        }
        return null;
    }

    /** User id from a valid bearer token; empty means "count by IP". */
    private Optional<String> signedInUser(HttpServletRequest req) {
        String h = req.getHeader("Authorization");
        if (h == null || !h.startsWith("Bearer ")) return Optional.empty();
        String token = h.substring(7);
        return jwt.validateToken(token) ? Optional.of("user:" + jwt.getUserIdFromToken(token)) : Optional.empty();
    }

    /** Honour X-Forwarded-For when behind a proxy; fall back to remote addr. */
    private static String clientIp(HttpServletRequest req) {
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            int comma = xff.indexOf(',');
            return comma > 0 ? xff.substring(0, comma).trim() : xff.trim();
        }
        return req.getRemoteAddr();
    }

    private record Rule(String pathPrefix, String method, long rpm, boolean perUser) {
        Rule(String pathPrefix, String method, long rpm) { this(pathPrefix, method, rpm, false); }
        String key(String who) { return pathPrefix + "|" + method + "|" + who; }
    }
}
