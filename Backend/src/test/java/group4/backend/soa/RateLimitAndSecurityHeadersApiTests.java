package group4.backend.soa;

import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.auth.AuthController;
import group4.backend.soa.auth.AuthPrincipal;
import group4.backend.soa.auth.AuthService;
import group4.backend.soa.auth.SecurityConfig;
import group4.backend.soa.controller.HealthController;
import group4.backend.soa.controller.UserController;
import group4.backend.soa.entity.User;
import group4.backend.soa.enums.Role;
import group4.backend.soa.error.ApiException;
import group4.backend.soa.error.GlobalExceptionHandler;
import group4.backend.soa.service.UserService;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({AuthController.class, UserController.class, HealthController.class})
@Import({SecurityConfig.class, AccessRules.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "app.rate-limit.enabled=true",
        "app.rate-limit.auth-per-minute=5",
        "app.rate-limit.ai-per-minute=10",
        "app.rate-limit.default-per-minute=120"
})
class RateLimitAndSecurityHeadersApiTests {
    private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");

    @Autowired MockMvc mvc;
    @MockitoBean Clock clock;
    @MockitoBean AuthService authService;
    @MockitoBean UserService userService;

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(NOW);
    }

    @Test
    void authLoginReturns429ProblemJsonWhenRateLimitExceeded() throws Exception {
        when(authService.login(any(), any())).thenThrow(ApiException.unauthorized("INVALID_CREDENTIALS", "Invalid credentials."));
        String ip = "203.0.113.10";

        for (int i = 1; i <= 5; i++) {
            mvc.perform(post("/auth/login")
                            .header("X-Forwarded-For", ip + ", 10.0.0.1")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"user@example.test\",\"password\":\"WrongPass123\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string("X-RateLimit-Limit", "5"))
                    .andExpect(header().string("X-RateLimit-Remaining", String.valueOf(5 - i)))
                    .andExpect(header().exists("X-RateLimit-Reset"))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
        }

        var blocked = mvc.perform(post("/auth/login")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.test\",\"password\":\"WrongPass123\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("X-RateLimit-Limit", "5"))
                .andExpect(header().string("X-RateLimit-Remaining", "0"))
                .andExpect(header().exists("X-RateLimit-Reset"))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.code").value("RATE_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.type").value("urn:keosan:problem:rate-limit-exceeded"))
                .andExpect(jsonPath("$.title").value("Too Many Requests"))
                .andReturn();

        long retryAfter = Long.parseLong(blocked.getResponse().getHeader(HttpHeaders.RETRY_AFTER));
        assertThat(retryAfter).isGreaterThanOrEqualTo(1L);
    }

    @Test
    void healthEndpointIsExemptFromRateLimiting() throws Exception {
        for (int i = 0; i < 15; i++) {
            mvc.perform(get("/health")
                            .header("X-Forwarded-For", "198.51.100.20"))
                    .andExpect(status().isOk())
                    .andExpect(header().doesNotExist("X-RateLimit-Limit"))
                    .andExpect(header().doesNotExist("X-RateLimit-Remaining"));
        }
    }

    @Test
    void securityHeadersArePresentAndSensitiveEndpointsUseNoStoreCacheControl() throws Exception {
        User customer = new User();
        customer.setId(42L);
        customer.setEmail("member@example.test");
        customer.setFullName("Member");
        customer.setPhone("0901234567");
        customer.setRole(Role.CUSTOMER);

        when(authService.authenticate("valid-token"))
                .thenReturn(Optional.of(new AuthPrincipal(42L, Role.CUSTOMER, 7L)));
        when(userService.getUserById(42L)).thenReturn(customer);

        mvc.perform(get("/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                        .header("X-Forwarded-For", "198.51.100.30"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string("X-RateLimit-Limit", "120"));

        mvc.perform(get("/swagger-ui.html"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"));

        mvc.perform(get("/openapi.yaml"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("X-API-Version")));
    }
}
