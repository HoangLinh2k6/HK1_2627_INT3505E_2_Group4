package group4.backend.soa.controller;

import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.auth.AuthPrincipal;
import group4.backend.soa.auth.AuthService;
import group4.backend.soa.auth.SecurityConfig;
import group4.backend.soa.entity.OwnerUpgradeRequest;
import group4.backend.soa.entity.User;
import group4.backend.soa.enums.OwnerRequestStatus;
import group4.backend.soa.enums.Role;
import group4.backend.soa.error.GlobalExceptionHandler;
import group4.backend.soa.repository.OwnerUpgradeRequestRepository;
import group4.backend.soa.repository.UserRepository;
import group4.backend.soa.service.OwnerUpgradeService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(OwnerUpgradeController.class)
@Import({
        SecurityConfig.class,
        AccessRules.class,
        GlobalExceptionHandler.class,
        OwnerUpgradeService.class
})
class OwnerUpgradeApiTests {
    private static final Instant NOW = Instant.parse("2026-12-09T05:00:00Z");

    @Autowired MockMvc mvc;
    @MockitoBean Clock clock;
    @MockitoBean AuthService authService;
    @MockitoBean OwnerUpgradeRequestRepository requestRepository;
    @MockitoBean UserRepository userRepository;

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(NOW);
        when(clock.withZone(any())).thenReturn(Clock.fixed(NOW, java.time.ZoneId.of("Asia/Ho_Chi_Minh")));
        when(authService.authenticate("customer")).thenReturn(Optional.of(new AuthPrincipal(10L, Role.CUSTOMER, 1L)));
        when(authService.authenticate("owner")).thenReturn(Optional.of(new AuthPrincipal(20L, Role.OWNER, 2L)));
        when(authService.authenticate("admin")).thenReturn(Optional.of(new AuthPrincipal(30L, Role.ADMIN, 3L)));
    }

    @Test
    void customerSubmitsOwnerUpgradeRequestSuccessfully() throws Exception {
        User customer = user(10L, "player@example.test", "Nguyen Van A", Role.CUSTOMER);
        when(userRepository.findById(10L)).thenReturn(Optional.of(customer));
        when(requestRepository.existsByUserIdAndStatus(10L, OwnerRequestStatus.PENDING)).thenReturn(false);
        when(requestRepository.save(any(OwnerUpgradeRequest.class))).thenAnswer(inv -> {
            OwnerUpgradeRequest saved = inv.getArgument(0);
            saved.setId(101L);
            return saved;
        });

        mvc.perform(post("/owner-requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "businessName": "Cụm Sân Cầu Giấy",
                                  "phone": "0901234567",
                                  "note": "Có 4 sân cầu lông trong nhà"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(101))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.businessName").value("Cụm Sân Cầu Giấy"))
                .andExpect(jsonPath("$.data.userRole").value("CUSTOMER"));
    }

    @Test
    void duplicatePendingRequestReturns409() throws Exception {
        User customer = user(10L, "player@example.test", "Nguyen Van A", Role.CUSTOMER);
        when(userRepository.findById(10L)).thenReturn(Optional.of(customer));
        when(requestRepository.existsByUserIdAndStatus(10L, OwnerRequestStatus.PENDING)).thenReturn(true);

        mvc.perform(post("/owner-requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "businessName": "Sân Mới",
                                  "phone": "0901234567"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OWNER_REQUEST_ALREADY_PENDING"));
    }

    @Test
    void invalidPhoneReturns400ProblemDetails() throws Exception {
        mvc.perform(post("/owner-requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "businessName": "A",
                                  "phone": "12345"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void customerCannotAccessAdminEndpoints() throws Exception {
        mvc.perform(get("/owner-requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        mvc.perform(post("/owner-requests/101/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    void adminListsAndApprovesRequestUpgradingUserToOwner() throws Exception {
        User customer = user(10L, "player@example.test", "Nguyen Van A", Role.CUSTOMER);
        OwnerUpgradeRequest req = pendingRequest(101L, customer);
        when(requestRepository.findByStatusOrderByCreatedAtDesc(OwnerRequestStatus.PENDING)).thenReturn(List.of(req));
        when(requestRepository.findWithUserById(101L)).thenReturn(Optional.of(req));
        when(requestRepository.save(any(OwnerUpgradeRequest.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        mvc.perform(get("/owner-requests?status=PENDING")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(101))
                .andExpect(jsonPath("$.data[0].status").value("PENDING"));

        mvc.perform(post("/owner-requests/101/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reviewNote\": \"Đã xác minh thông tin cơ sở\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.userRole").value("OWNER"))
                .andExpect(jsonPath("$.data.reviewedBy").value(30))
                .andExpect(jsonPath("$.data.reviewNote").value("Đã xác minh thông tin cơ sở"));

        assertThat(customer.getRole()).isEqualTo(Role.OWNER);
        verify(userRepository).save(customer);
    }

    @Test
    void adminRejectsRequestLeavingUserAsCustomer() throws Exception {
        User customer = user(10L, "player@example.test", "Nguyen Van A", Role.CUSTOMER);
        OwnerUpgradeRequest req = pendingRequest(102L, customer);
        when(requestRepository.findWithUserById(102L)).thenReturn(Optional.of(req));
        when(requestRepository.save(any(OwnerUpgradeRequest.class))).thenAnswer(inv -> inv.getArgument(0));

        mvc.perform(post("/owner-requests/102/reject")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reviewNote\": \"Thiếu địa chỉ cơ sở\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.userRole").value("CUSTOMER"))
                .andExpect(jsonPath("$.data.reviewNote").value("Thiếu địa chỉ cơ sở"));

        assertThat(customer.getRole()).isEqualTo(Role.CUSTOMER);
    }

    private static User user(Long id, String email, String name, Role role) {
        User u = new User();
        u.setId(id);
        u.setEmail(email);
        u.setFullName(name);
        u.setRole(role);
        return u;
    }

    private static OwnerUpgradeRequest pendingRequest(Long id, User user) {
        OwnerUpgradeRequest r = new OwnerUpgradeRequest();
        r.setId(id);
        r.setUser(user);
        r.setBusinessName("Cụm Sân Cầu Giấy");
        r.setPhone("0901234567");
        r.setStatus(OwnerRequestStatus.PENDING);
        r.setCreatedAt(LocalDateTime.of(2026, 12, 9, 10, 0));
        return r;
    }
}
