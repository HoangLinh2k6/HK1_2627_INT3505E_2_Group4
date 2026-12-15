package group4.backend.soa;

import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.auth.AuthPrincipal;
import group4.backend.soa.auth.AuthService;
import group4.backend.soa.auth.SecurityConfig;
import group4.backend.soa.controller.BookingController;
import group4.backend.soa.controller.ReviewController;
import group4.backend.soa.controller.SportTypeController;
import group4.backend.soa.controller.UserController;
import group4.backend.soa.controller.VenueController;
import group4.backend.soa.entity.Booking;
import group4.backend.soa.entity.Court;
import group4.backend.soa.entity.User;
import group4.backend.soa.entity.Venue;
import group4.backend.soa.enums.Role;
import group4.backend.soa.error.GlobalExceptionHandler;
import group4.backend.soa.repository.ReviewRepository;
import group4.backend.soa.repository.SportTypeRepository;
import group4.backend.soa.service.BookingService;
import group4.backend.soa.service.ReviewService;
import group4.backend.soa.service.SportTypeService;
import group4.backend.soa.service.UserService;
import group4.backend.soa.service.VenueService;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({
        BookingController.class,
        VenueController.class,
        SportTypeController.class,
        UserController.class,
        ReviewController.class
})
@Import({SecurityConfig.class, AccessRules.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = "app.rate-limit.enabled=false")
class SecurityAuditApiTests {
    private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");

    @Autowired MockMvc mvc;
    @MockitoBean Clock clock;
    @MockitoBean AuthService authService;
    @MockitoBean BookingService bookingService;
    @MockitoBean VenueService venueService;
    @MockitoBean SportTypeService sportTypeService;
    @MockitoBean SportTypeRepository sportTypeRepository;
    @MockitoBean UserService userService;
    @MockitoBean ReviewService reviewService;
    @MockitoBean ReviewRepository reviewRepository;

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(NOW);
        when(authService.authenticate("customer-a"))
                .thenReturn(Optional.of(new AuthPrincipal(101L, Role.CUSTOMER, 1L)));
        when(authService.authenticate("invalid-token"))
                .thenReturn(Optional.empty());
    }

    @Test
    void bolaPreventsCustomerAFromViewingOrCancellingCustomerBBooking() throws Exception {
        User owner = new User();
        owner.setId(200L);
        owner.setRole(Role.OWNER);

        Venue venue = new Venue();
        venue.setId(10L);
        venue.setOwner(owner);

        Court court = new Court();
        court.setId(20L);
        court.setVenue(venue);

        User customerB = new User();
        customerB.setId(102L);
        customerB.setRole(Role.CUSTOMER);

        Booking customerBBooking = new Booking();
        customerBBooking.setId(55L);
        customerBBooking.setUser(customerB);
        customerBBooking.setCourt(court);

        when(bookingService.getBookingById(55L)).thenReturn(customerBBooking);

        mvc.perform(get("/bookings/55")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer-a"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

        mvc.perform(post("/bookings/55/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer-a"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

        verify(bookingService, never()).cancelBooking(anyLong());
    }

    @Test
    void bflaBlocksCustomerFromAdminAndOwnerOnlyEndpoints() throws Exception {
        mvc.perform(post("/sport-types")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer-a")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Pickleball\"}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        mvc.perform(post("/venues")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer-a")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Unauthorized Venue\",\"city\":\"Hanoi\",\"district\":\"Cau Giay\",\"address\":\"123 Street\"}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    void brokenAuthRejectsMissingAndInvalidBearerTokens() throws Exception {
        mvc.perform(get("/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));

        mvc.perform(post("/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"court\":{\"id\":1},\"startTime\":\"2030-01-02T17:00:00+07:00\",\"endTime\":\"2030-01-02T18:00:00+07:00\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));

        mvc.perform(get("/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("INVALID_ACCESS_TOKEN"));
    }

    @Test
    void inputValidationReturnsRfc9457WithoutLeakingStackTrace() throws Exception {
        var invalidReview = mvc.perform(put("/reviews/1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer-a")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":9,\"comment\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors").isArray())
                .andReturn();

        String reviewBody = invalidReview.getResponse().getContentAsString();
        assertThat(reviewBody).doesNotContain("java.lang", "Exception", "stackTrace");

        var missingBookingFields = mvc.perform(post("/bookings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer-a")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.type").isString())
                .andReturn();

        String bookingBody = missingBookingFields.getResponse().getContentAsString();
        assertThat(bookingBody).doesNotContain("java.lang", "Exception", "stackTrace");
    }
}
