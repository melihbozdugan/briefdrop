package com.example.briefdrop.service;

import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Small dependency-free, in-memory rate limiter for the public upload endpoints.
 *
 * <p>It allows at most {@value #MAX_REQUESTS_PER_WINDOW} upload requests per
 * IP + portal key in a rolling one-minute window. A single application instance
 * is assumed; for a multi-node deployment a shared store (Redis) would be used.</p>
 */
@Component
public class PortalRateLimiter {

    public static final int MAX_REQUESTS_PER_WINDOW = 20;
    public static final long WINDOW_MILLIS = 60_000L;

    private final Map<String, Deque<Long>> requests = new ConcurrentHashMap<>();

    public boolean tryAcquire(String ipAddress, String portalKey) {
        long now = System.currentTimeMillis();
        String ip = (ipAddress == null || ipAddress.isBlank()) ? "unknown" : ipAddress.trim();
        String key = ip + "|" + (portalKey == null ? "" : portalKey);

        Deque<Long> window = requests.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        synchronized (window) {
            long cutoff = now - WINDOW_MILLIS;
            while (!window.isEmpty() && window.peekFirst() <= cutoff) {
                window.removeFirst();
            }
            if (window.size() >= MAX_REQUESTS_PER_WINDOW) {
                return false;
            }
            window.addLast(now);
            return true;
        }
    }

    /** Test hook: clears all recorded windows. */
    public void clear() {
        requests.clear();
    }
}
