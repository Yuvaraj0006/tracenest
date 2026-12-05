package com.tracenest.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;

/**
 * AdminWriteApiKeyFilter – Optional API-key guard for mutating REST operations
 * ({@code POST}, {@code PUT}, {@code PATCH}, {@code DELETE}) under {@code /api/v1/**}.
 *
 * <p>Enabled only when {@code TRACENEST_ADMIN_API_KEY} ({@code tracenest.security.admin-api-key})
 * is non-blank. When disabled, all routes remain accessible as before. OTLP trace ingestion
 * ({@code POST /api/v1/traces}) is always excluded because it enforces {@code OTLP_API_KEY}
 * independently via {@code x-tracenest-api-key}.</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class AdminWriteApiKeyFilter extends OncePerRequestFilter {

    public static final String ADMIN_API_KEY_HEADER = "x-tracenest-admin-key";

    private static final Set<String> WRITE_METHODS = Set.of(
            HttpMethod.POST.name(),
            HttpMethod.PUT.name(),
            HttpMethod.PATCH.name(),
            HttpMethod.DELETE.name()
    );

    private final String configuredAdminApiKey;

    public AdminWriteApiKeyFilter(
            @Value("${tracenest.security.admin-api-key:}") String configuredAdminApiKey
    ) {
        this.configuredAdminApiKey = configuredAdminApiKey == null ? "" : configuredAdminApiKey.trim();
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (configuredAdminApiKey.isEmpty() || !requiresAdminKey(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        String suppliedKey = request.getHeader(ADMIN_API_KEY_HEADER);
        if (suppliedKey == null || !constantTimeEquals(configuredAdminApiKey, suppliedKey.trim())) {
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write(
                    "{\"status\":401,\"error\":\"Unauthorized\",\"message\":\"Missing or invalid x-tracenest-admin-key header.\"}"
            );
            return;
        }

        filterChain.doFilter(request, response);
    }

    private static boolean requiresAdminKey(HttpServletRequest request) {
        String method = request.getMethod();
        if (method == null || !WRITE_METHODS.contains(method.toUpperCase())) {
            return false;
        }
        String normalizedPath = extractNormalizedPath(request);
        if (!normalizedPath.startsWith("/v1/")) {
            return false;
        }
        // OTLP trace ingestion uses OTLP_API_KEY (`x-tracenest-api-key`) independently
        return !"/v1/traces".equals(normalizedPath) && !"/v1/traces/".equals(normalizedPath);
    }

    private static String extractNormalizedPath(HttpServletRequest request) {
        String path = request.getServletPath();
        if (path == null || path.isEmpty()) {
            path = request.getRequestURI();
        }
        if (path == null) {
            return "";
        }
        if (path.startsWith("/api/")) {
            return path.substring(4);
        }
        return path;
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8)
        );
    }
}
