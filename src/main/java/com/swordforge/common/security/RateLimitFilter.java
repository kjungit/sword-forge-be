package com.swordforge.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 요청 제한 (출시 전): a token bucket per signed-in user, or per client address before sign-in.
 * {@code requestsPerSecond} refill, up to {@code burst}; over that is 429 in the API envelope. Health checks are
 * free. One server instance only (the buckets live in memory).
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private final double perSecond;
    private final double burst;
    private final Map<String, double[]> buckets = new ConcurrentHashMap<>();

    public RateLimitFilter(double perSecond, double burst) {
        this.perSecond = perSecond;
        this.burst = burst;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.startsWith("/actuator/health") || path.equals("/api/v1/health");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!take(keyOf(request))) {
            response.setHeader("Retry-After", "1");
            JsonErrors.write(response, 429, "too many requests");
            return;
        }
        chain.doFilter(request, response);
    }

    private String keyOf(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
            return "u:" + auth.getName();
        }
        return "a:" + request.getRemoteAddr();
    }

    boolean take(String key) {
        long now = System.nanoTime();
        if (buckets.size() > 50_000) {
            buckets.clear();   // crude cap on memory; a cleared bucket starts full
        }
        double[] bucket = buckets.computeIfAbsent(key, k -> new double[]{burst, now});
        synchronized (bucket) {
            double elapsed = (now - (long) bucket[1]) / 1e9;
            bucket[0] = Math.min(burst, bucket[0] + elapsed * perSecond);
            bucket[1] = now;
            if (bucket[0] < 1) {
                return false;
            }
            bucket[0] -= 1;
            return true;
        }
    }
}
