package group4.backend.soa.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLoggingFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        long startNanos = System.nanoTime();
        try {
            filterChain.doFilter(request, response);
        } finally {
            long durationMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
            int status = response.getStatus();
            String method = request.getMethod();
            String path = request.getRequestURI();

            if (status >= 500) {
                log.error("HTTP request: method={}, path={}, status={}, durationMs={}", method, path, status, durationMs);
            } else if (status >= 400) {
                log.warn("HTTP request: method={}, path={}, status={}, durationMs={}", method, path, status, durationMs);
            } else {
                log.info("HTTP request: method={}, path={}, status={}, durationMs={}", method, path, status, durationMs);
            }
        }
    }
}
