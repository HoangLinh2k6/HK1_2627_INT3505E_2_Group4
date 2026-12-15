package group4.backend.soa.config;

import group4.backend.soa.auth.AuthPrincipal;
import group4.backend.soa.error.ApiErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

public class RateLimitFilter extends OncePerRequestFilter {
    public static final String HEADER_LIMIT = "X-RateLimit-Limit";
    public static final String HEADER_REMAINING = "X-RateLimit-Remaining";
    public static final String HEADER_RESET = "X-RateLimit-Reset";

    private static final double WINDOW_MILLIS = 60_000.0;
    private static final Pattern DAMAGE_ASSESSMENT_PATTERN =
            Pattern.compile("^/equipment-rentals/[^/]+/damage-assessment$");

    private final RateLimitProperties properties;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<Clock> clockProvider;
    private final ConcurrentHashMap<String, TokenBucket> buckets = new ConcurrentHashMap<>();

    public RateLimitFilter(RateLimitProperties properties,
                           ObjectMapper objectMapper,
                           ObjectProvider<Clock> clockProvider) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.clockProvider = clockProvider;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (!properties.isEnabled() || shouldBypass(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = extractPath(request);
        String method = request.getMethod();
        Tier tier = resolveTier(method, path);
        int limit = resolveLimit(tier);
        if (limit <= 0) {
            filterChain.doFilter(request, response);
            return;
        }

        String bucketKey = resolveBucketKey(tier, request);
        Instant now = clockProvider.getIfAvailable(Clock::systemUTC).instant();
        long nowMillis = now.toEpochMilli();

        TokenBucket bucket = buckets.computeIfAbsent(bucketKey, ignored -> new TokenBucket(limit, nowMillis));
        ConsumptionResult result = bucket.tryConsume(limit, nowMillis);

        response.setHeader(HEADER_LIMIT, String.valueOf(limit));
        response.setHeader(HEADER_REMAINING, String.valueOf(result.remaining()));
        response.setHeader(HEADER_RESET, String.valueOf(result.resetEpochSeconds()));

        if (!result.allowed()) {
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(result.retryAfterSeconds()));
            String detail = "Rate limit exceeded (" + limit + " requests per minute). Please retry after "
                    + result.retryAfterSeconds() + " second(s).";
            ApiErrorResponse problem = ApiErrorResponse.of(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "RATE_LIMIT_EXCEEDED",
                    detail,
                    request.getRequestURI(),
                    now
            );
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            objectMapper.writeValue(response.getWriter(), problem);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private boolean shouldBypass(HttpServletRequest request) {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }
        String path = extractPath(request);
        return "/health".equals(path)
                || "/swagger-ui.html".equals(path)
                || "/swagger-ui".equals(path)
                || path.startsWith("/swagger-ui/")
                || "/openapi.yaml".equals(path)
                || "/v3/api-docs".equals(path)
                || path.startsWith("/v3/api-docs/");
    }

    private Tier resolveTier(String method, String path) {
        if (HttpMethod.POST.matches(method) && ("/auth/login".equals(path) || "/auth/register".equals(path))) {
            return Tier.AUTH;
        }
        if ("/ai".equals(path) || path.startsWith("/ai/") || DAMAGE_ASSESSMENT_PATTERN.matcher(path).matches()) {
            return Tier.AI;
        }
        return Tier.DEFAULT;
    }

    private int resolveLimit(Tier tier) {
        return switch (tier) {
            case AUTH -> properties.getAuthPerMinute();
            case AI -> properties.getAiPerMinute();
            case DEFAULT -> properties.getDefaultPerMinute();
        };
    }

    private String resolveBucketKey(Tier tier, HttpServletRequest request) {
        if (tier == Tier.AUTH) {
            return "auth:ip:" + extractClientIp(request);
        }
        String subject = resolveAuthenticatedSubject();
        if (subject == null) {
            subject = "ip:" + extractClientIp(request);
        }
        return tier.prefix + ":" + subject;
    }

    private String resolveAuthenticatedSubject() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal
                && principal.userId() != null) {
            return "user:" + principal.userId();
        }
        return null;
    }

    static String extractClientIp(HttpServletRequest request) {
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            String first = forwardedFor.split(",")[0].trim();
            if (!first.isEmpty()) {
                return first;
            }
        }
        String remoteAddr = request.getRemoteAddr();
        return (remoteAddr == null || remoteAddr.isBlank()) ? "unknown" : remoteAddr.trim();
    }

    static String extractPath(HttpServletRequest request) {
        String servletPath = request.getServletPath();
        if (servletPath != null && !servletPath.isEmpty()) {
            return servletPath;
        }
        String uri = request.getRequestURI();
        if (uri == null) {
            return "";
        }
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            return uri.substring(contextPath.length());
        }
        return uri;
    }

    private enum Tier {
        AUTH("auth"),
        AI("ai"),
        DEFAULT("default");

        private final String prefix;

        Tier(String prefix) {
            this.prefix = prefix;
        }
    }

    private record ConsumptionResult(boolean allowed, int remaining, long resetEpochSeconds, long retryAfterSeconds) {}

    private static final class TokenBucket {
        private double tokens;
        private long lastRefillMillis;

        private TokenBucket(int capacity, long nowMillis) {
            this.tokens = capacity;
            this.lastRefillMillis = nowMillis;
        }

        private synchronized ConsumptionResult tryConsume(int capacity, long nowMillis) {
            long elapsedMillis = Math.max(0L, nowMillis - lastRefillMillis);
            if (elapsedMillis > 0L) {
                double refilled = (elapsedMillis * (double) capacity) / WINDOW_MILLIS;
                tokens = Math.min(capacity, tokens + refilled);
                lastRefillMillis = nowMillis;
            }

            if (tokens >= 1.0) {
                tokens -= 1.0;
                int remaining = (int) Math.floor(tokens);
                double missingTokens = capacity - tokens;
                long millisToFull = (long) Math.ceil((missingTokens * WINDOW_MILLIS) / capacity);
                long resetEpochSeconds = (nowMillis + millisToFull + 999L) / 1000L;
                return new ConsumptionResult(true, remaining, resetEpochSeconds, 0L);
            }

            double neededTokens = 1.0 - tokens;
            long waitMillis = (long) Math.ceil((neededTokens * WINDOW_MILLIS) / capacity);
            long retryAfterSeconds = Math.max(1L, (waitMillis + 999L) / 1000L);
            long resetEpochSeconds = (nowMillis + waitMillis + 999L) / 1000L;
            return new ConsumptionResult(false, 0, resetEpochSeconds, retryAfterSeconds);
        }
    }
}
