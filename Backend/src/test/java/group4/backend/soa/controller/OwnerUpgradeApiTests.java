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
                .andExpect(jsonPath("$.data.userRole").value("CUSTOMER"))
                .andExpect(jsonPath("$.data.kycComplete").value(false));
    }

    @Test
    void customerSubmitsFullKycAndReceivesMaskedPiiWithoutPlaintext() throws Exception {
        User customer = user(10L, "player@example.test", "Nguyen Van A", Role.CUSTOMER);
        customer.setPhone("0912345678");
        when(userRepository.findById(10L)).thenReturn(Optional.of(customer));
        when(requestRepository.existsByUserIdAndStatus(10L, OwnerRequestStatus.PENDING)).thenReturn(false);
        when(requestRepository.save(any(OwnerUpgradeRequest.class))).thenAnswer(inv -> {
            OwnerUpgradeRequest saved = inv.getArgument(0);
            saved.setId(205L);
            return saved;
        });

        var result = mvc.perform(post("/owner-requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "businessName": "Cụm Sân Mỹ Đình",
                                  "phone": "0901234567",
                                  "note": "Khai trương tháng 1",
                                  "idCardNumber": "001202009012",
                                  "businessLicenseNumber": "0109876543",
                                  "sportsLicenseNumber": "GCN-TT-2026-01",
                                  "bankName": "Vietcombank",
                                  "bankAccountNumber": "190345675678",
                                  "bankAccountHolder": "NGUYEN VAN A"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(205))
                .andExpect(jsonPath("$.data.kycComplete").value(true))
                .andExpect(jsonPath("$.data.applicantFullName").value("Nguyen Van A"))
                .andExpect(jsonPath("$.data.applicantEmail").value("player@example.test"))
                .andExpect(jsonPath("$.data.applicantPhone").value("0912345678"))
                .andExpect(jsonPath("$.data.businessLicenseNumber").value("0109876543"))
                .andExpect(jsonPath("$.data.sportsLicenseNumber").value("GCN-TT-2026-01"))
                .andExpect(jsonPath("$.data.bankName").value("Vietcombank"))
                .andExpect(jsonPath("$.data.bankAccountHolder").value("NGUYEN VAN A"))
                .andExpect(jsonPath("$.data.idCardNumberMasked").value("********9012"))
                .andExpect(jsonPath("$.data.bankAccountNumberMasked").value("********5678"))
                .andExpect(jsonPath("$.data.idCardNumber").doesNotExist())
                .andExpect(jsonPath("$.data.bankAccountNumber").doesNotExist())
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertThat(body).doesNotContain("001202009012", "190345675678");
    }

    @Test
    void invalidKycIdCardOrBankAccountReturns400ProblemDetailsWithoutEchoingPii() throws Exception {
        var badIdCard = mvc.perform(post("/owner-requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "businessName": "Cụm Sân Mỹ Đình",
                                  "phone": "0901234567",
                                  "idCardNumber": "123456"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andReturn();
        assertThat(badIdCard.getResponse().getContentAsString()).doesNotContain("123456");

        var badBankAccount = mvc.perform(post("/owner-requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "businessName": "Cụm Sân Mỹ Đình",
                                  "phone": "0901234567",
                                  "bankAccountNumber": "VCB12345ABC"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andReturn();
        assertThat(badBankAccount.getResponse().getContentAsString()).doesNotContain("VCB12345ABC");
    }

    @Test
    void adminListShowsFullApplicantAndKycDetailsForVerification() throws Exception {
        User customer = user(10L, "player@example.test", "Nguyen Van A", Role.CUSTOMER);
        customer.setPhone("0912345678");
        OwnerUpgradeRequest req = pendingRequest(301L, customer);
        req.setIdCardNumber("001202009012");
        req.setBusinessLicenseNumber("0109876543");
        req.setBankName("Vietcombank");
        req.setBankAccountNumber("190345675678");
        req.setBankAccountHolder("NGUYEN VAN A");

        when(requestRepository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(req));

        mvc.perform(get("/owner-requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].applicantFullName").value("Nguyen Van A"))
                .andExpect(jsonPath("$.data[0].applicantEmail").value("player@example.test"))
                .andExpect(jsonPath("$.data[0].applicantPhone").value("0912345678"))
                .andExpect(jsonPath("$.data[0].kycComplete").value(true))
                .andExpect(jsonPath("$.data[0].idCardNumber").value("001202009012"))
                .andExpect(jsonPath("$.data[0].bankAccountNumber").value("190345675678"))
                .andExpect(jsonPath("$.data[0].idCardNumberMasked").value("********9012"))
                .andExpect(jsonPath("$.data[0].bankAccountNumberMasked").value("********5678"));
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
