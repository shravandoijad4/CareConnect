package com.careconnect.patient_service.logging;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;

/**
 * Runs before every HTTP request reaches a controller.
 *
 * 1. Gives the request an id (or reuses the caller's X-Request-Id header).
 * 2. Remembers who is calling (X-User-Id header, until real login is added).
 * 3. After the request finishes, logs one line: method, path, status, duration.
 *
 * The request id is also sent back in the X-Request-Id response header, so a
 * client that reports an error can give you the id and you can find every log
 * line and audit entry for that exact request.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLoggingFilter extends OncePerRequestFilter {

    public static final String REQUEST_ID_HEADER = "X-Request-Id";
    public static final String USER_ID_HEADER = "X-User-Id";
    private static final String ANONYMOUS = "anonymous";

    // Header values end up in logs, so only accept safe characters.
    // This blocks "log injection" (e.g. someone sending fake log lines via newlines).
    private static final Pattern SAFE_REQUEST_ID = Pattern.compile("[A-Za-z0-9-]{1,64}");
    private static final Pattern SAFE_USER_ID = Pattern.compile("[A-Za-z0-9._@-]{1,100}");

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String requestId = safeOr(request.getHeader(REQUEST_ID_HEADER), SAFE_REQUEST_ID,
                UUID.randomUUID().toString());
        String userId = safeOr(request.getHeader(USER_ID_HEADER), SAFE_USER_ID, ANONYMOUS);

        MDC.put(RequestContext.REQUEST_ID, requestId);
        MDC.put(RequestContext.USER_ID, userId);
        MDC.put(RequestContext.CLIENT_IP, request.getRemoteAddr());
        response.setHeader(REQUEST_ID_HEADER, requestId);

        long start = System.currentTimeMillis();
        try {
            chain.doFilter(request, response);
        } finally {
            long durationMs = System.currentTimeMillis() - start;
            log.info("{} {} -> {} ({} ms)",
                    request.getMethod(), request.getRequestURI(), response.getStatus(), durationMs);
            MDC.clear(); // threads are reused, so always clean up
        }
    }

    /** Don't log health checks; monitoring tools call them constantly. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/actuator");
    }

    private static String safeOr(String value, Pattern pattern, String fallback) {
        return value != null && pattern.matcher(value).matches() ? value : fallback;
    }
}
