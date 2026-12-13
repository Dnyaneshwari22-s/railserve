package com.railserve.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Fixed-window rate limit per client IP for the sensitive POST endpoints (auth and OTP).
 * Limitation: counters live in this instance's memory, so with N instances the effective limit is N x limit.
 * A shared store (Redis) or the load balancer / API gateway would enforce it globally.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {
    private static final long WINDOW_MS = 60_000;
    private final Map<String, long[]> windows = new ConcurrentHashMap<>(); // key -> {windowStart, count}
    @Value("${railserve.rate-limit-per-minute:30}") private int limit;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        String p = req.getRequestURI();
        return !"POST".equals(req.getMethod()) || !(p.startsWith("/api/auth/") || p.endsWith("/otp") || p.endsWith("/verify-otp"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws IOException, jakarta.servlet.ServletException {
        long now = System.currentTimeMillis();
        String key = req.getRemoteAddr() + (req.getRequestURI().startsWith("/api/auth/") ? ":auth" : ":otp");
        long count = windows.compute(key, (k, w) -> (w == null || now - w[0] >= WINDOW_MS) ? new long[]{now, 1} : new long[]{w[0], w[1] + 1})[1];
        if (windows.size() > 10_000) windows.entrySet().removeIf(e -> now - e.getValue()[0] >= WINDOW_MS);
        if (count > limit) {
            res.setStatus(429);
            res.setHeader("Retry-After", "60");
            res.setContentType("application/json");
            res.getWriter().write("{\"status\":429,\"message\":\"Too many requests, try again later\"}");
            return;
        }
        chain.doFilter(req, res);
    }
}
