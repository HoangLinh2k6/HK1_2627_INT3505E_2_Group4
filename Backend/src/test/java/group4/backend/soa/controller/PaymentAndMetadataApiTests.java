package group4.backend.soa.controller;

import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.auth.AuthPrincipal;
import group4.backend.soa.auth.AuthService;
import group4.backend.soa.auth.SecurityConfig;
import group4.backend.soa.entity.AddonOrder;
import group4.backend.soa.entity.Booking;
import group4.backend.soa.entity.Court;
import group4.backend.soa.entity.Payment;
import group4.backend.soa.entity.SportType;
import group4.backend.soa.entity.StringListConverter;
import group4.backend.soa.entity.User;
import group4.backend.soa.entity.Venue;
import group4.backend.soa.enums.BookingStatus;
import group4.backend.soa.enums.CourtStatus;
import group4.backend.soa.enums.PaymentMethod;
import group4.backend.soa.enums.PaymentStatus;
import group4.backend.soa.enums.Role;
import group4.backend.soa.error.ApiException;
import group4.backend.soa.error.GlobalExceptionHandler;
import group4.backend.soa.repository.AddonStore;
import group4.backend.soa.repository.BookingRepository;
import group4.backend.soa.repository.PaymentRepository;
import group4.backend.soa.repository.SportTypeRepository;
import group4.backend.soa.service.BookingService;
import group4.backend.soa.service.CourtSchedule;
import group4.backend.soa.service.CourtService;
import group4.backend.soa.service.PaymentService;
import group4.backend.soa.service.SportTypeService;
import group4.backend.soa.service.UserService;
import group4.backend.soa.service.VenueSearch;
import group4.backend.soa.service.VenueService;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest({
        VenueController.class,
        VenueCourtController.class,
        CourtController.class,
        BookingController.class,
        BookingPaymentController.class,
        PaymentController.class
})
@Import({SecurityConfig.class, AccessRules.class, GlobalExceptionHandler.class})
class PaymentAndMetadataApiTests {
    private static final Instant NOW = Instant.parse("2026-12-01T09:00:00Z");

    @Autowired MockMvc mvc;
    @MockitoBean Clock clock;
    @MockitoBean AuthService authService;
    @MockitoBean VenueService venueService;
    @MockitoBean VenueSearch venueSearch;
    @MockitoBean CourtService courtService;
    @MockitoBean SportTypeService sportTypeService;
    @MockitoBean SportTypeRepository sportTypeRepository;
    @MockitoBean UserService userService;
    @MockitoBean BookingService bookingService;
    @MockitoBean PaymentService paymentService;

    private User customer;
    private User owner;
    private Venue venue;
    private Court court;
    private Booking booking;

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(NOW);
        when(authService.authenticate("customer")).thenReturn(Optional.of(new AuthPrincipal(1L, Role.CUSTOMER, 1L)));
        when(authService.authenticate("owner")).thenReturn(Optional.of(new AuthPrincipal(2L, Role.OWNER, 2L)));

        customer = new User();
        customer.setId(1L);
        customer.setEmail("customer@test.local");
        customer.setFullName("Customer");
        customer.setRole(Role.CUSTOMER);

        owner = new User();
        owner.setId(2L);
        owner.setEmail("owner@test.local");
        owner.setFullName("Owner");
        owner.setRole(Role.OWNER);

        venue = new Venue();
        venue.setId(10L);
        venue.setOwner(owner);
        venue.setName("My Dinh Arena");

        SportType football = new SportType();
        football.setId(1L);
        football.setName("Football");

        court = new Court();
        court.setId(20L);
        court.setVenue(venue);
        court.setSportType(football);
        court.setName("Pitch 1");
        court.setStatus(CourtStatus.AVAILABLE);

        booking = new Booking();
        booking.setId(30L);
        booking.setUser(customer);
        booking.setCourt(court);
        booking.setTotalPrice(BigDecimal.valueOf(300_000));
        booking.setStatus(BookingStatus.CONFIRMED);
    }

    @Test
    void venueAndCourtEndpointsPersistMetadataAndSupportExplicitNullTeamSize() throws Exception {
        StringListConverter converter = new StringListConverter();
        assertThat(converter.convertToDatabaseColumn(List.of("parking", "lights", "parking"))).isEqualTo("parking,lights");
        assertThat(converter.convertToEntityAttribute("parking,lights")).containsExactly("parking", "lights");

        when(userService.getUserById(2L)).thenReturn(owner);
        when(venueService.createVenue(any())).thenAnswer(inv -> {
            Venue v = inv.getArgument(0);
            v.setId(10L);
            return v;
        });

        mvc.perform(post("/venues")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "My Dinh Arena",
                                  "city": "Ha Noi",
                                  "district": "Nam Tu Liem",
                                  "amenities": ["parking", "lights"],
                                  "imageKey": "pitch-2"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amenities[0]").value("parking"))
                .andExpect(jsonPath("$.amenities[1]").value("lights"))
                .andExpect(jsonPath("$.imageKey").value("pitch-2"));

        when(courtService.getCourtById(20L)).thenReturn(court);
        when(courtService.updateCourt(eq(20L), any(), eq(true))).thenAnswer(inv -> {
            Court patch = inv.getArgument(1);
            court.setTeamSize(patch.getTeamSize());
            court.setDescription(patch.getDescription());
            court.setImageKey(patch.getImageKey());
            return court;
        });

        mvc.perform(put("/courts/20")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Badminton Court 1",
                                  "teamSize": null,
                                  "description": "Indoor synthetic mat",
                                  "imageKey": "pitch-3"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.teamSize").doesNotExist())
                .andExpect(jsonPath("$.description").value("Indoor synthetic mat"))
                .andExpect(jsonPath("$.imageKey").value("pitch-3"));
    }

    @Test
    void bookingNoteAndCancelReasonAreAcceptedAlongsideLegacyEmptyCancelBody() throws Exception {
        when(userService.getUserById(1L)).thenReturn(customer);
        when(bookingService.createBooking(any())).thenAnswer(inv -> {
            Booking b = inv.getArgument(0);
            b.setId(30L);
            b.setStatus(BookingStatus.PENDING);
            b.setTotalPrice(BigDecimal.valueOf(300_000));
            return b;
        });

        mvc.perform(post("/bookings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "court": {"id": 20},
                                  "startTime": "2030-01-02T18:00:00+07:00",
                                  "endTime": "2030-01-02T19:00:00+07:00",
                                  "note": "Need 2 extra bibs"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.note").value("Need 2 extra bibs"));

        when(bookingService.getBookingById(30L)).thenReturn(booking);

        mvc.perform(patch("/bookings/30/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "Heavy rain"}
                                """))
                .andExpect(status().isOk());
        verify(bookingService).cancelBooking(30L, "Heavy rain");

        mvc.perform(patch("/bookings/30/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer"))
                .andExpect(status().isOk());
        verify(bookingService).cancelBooking(30L);
    }

    @Test
    void paymentConfirmAndCancelEnforceRoleAndOwnership() throws Exception {
        Payment pending = new Payment();
        pending.setId(55L);
        pending.setBooking(booking);
        pending.setAmount(BigDecimal.valueOf(350_000));
        pending.setMethod(PaymentMethod.CASH);
        pending.setStatus(PaymentStatus.PENDING);

        when(paymentService.getPaymentById(55L)).thenReturn(pending);
        when(paymentService.confirmPayment(55L, "RCPT-001")).thenAnswer(inv -> {
            pending.setStatus(PaymentStatus.SUCCEEDED);
            pending.setTransactionRef("RCPT-001");
            pending.setPaidAt(LocalDateTime.of(2026, 12, 1, 16, 0));
            return pending;
        });

        // Customer cannot confirm payment collection
        mvc.perform(post("/payments/55/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer"))
                .andExpect(status().isForbidden());

        // Venue owner confirms receipt
        mvc.perform(post("/payments/55/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"transactionRef": "RCPT-001"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.transactionRef").value("RCPT-001"));

        // Customer can cancel a pending payment attempt
        Payment second = new Payment();
        second.setId(56L);
        second.setBooking(booking);
        second.setAmount(BigDecimal.valueOf(50_000));
        second.setMethod(PaymentMethod.MOMO);
        second.setStatus(PaymentStatus.FAILED);
        when(paymentService.getPaymentById(56L)).thenReturn(second);
        when(paymentService.cancelPayment(56L)).thenReturn(second);

        mvc.perform(post("/payments/56/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"));
    }

    @Test
    void paymentServiceIncludesDeliveredAddonsSupportsIdempotencyAndTracksLifecycle() {
        PaymentRepository paymentRepo = mock(PaymentRepository.class);
        BookingRepository bookingRepo = mock(BookingRepository.class);
        AddonStore addonStore = mock(AddonStore.class);
        EntityManager em = mock(EntityManager.class);
        CourtSchedule schedule = new CourtSchedule(Clock.fixed(NOW, ZoneOffset.UTC));
        PaymentService service = new PaymentService(paymentRepo, bookingRepo, addonStore, schedule, em);

        AddonOrder deliveredWater = new AddonOrder();
        deliveredWater.setQuantity(2);
        deliveredWater.setUnitPrice(BigDecimal.valueOf(20_000));
        deliveredWater.setDeliveredAt(LocalDateTime.of(2026, 12, 1, 15, 30));

        AddonOrder undeliveredTowel = new AddonOrder();
        undeliveredTowel.setQuantity(1);
        undeliveredTowel.setUnitPrice(BigDecimal.valueOf(15_000));

        when(bookingRepo.lockById(30L)).thenReturn(Optional.of(booking));
        when(addonStore.orders(30L)).thenReturn(List.of(deliveredWater, undeliveredTowel));
        when(paymentRepo.findByBookingId(30L)).thenReturn(List.of());
        when(paymentRepo.save(any())).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            if (p.getId() == null) p.setId(77L);
            return p;
        });

        // Total bill = 300,000 (court) + 40,000 (delivered water) = 340,000
        Payment created = service.initiatePayment(30L, PaymentMethod.BANK_TRANSFER, "idem-pay-1");
        assertThat(created.getAmount()).isEqualByComparingTo("340000");
        assertThat(created.getStatus()).isEqualTo(PaymentStatus.PENDING);

        // Idempotent replay with same key & method returns existing payment; different method throws 409
        when(paymentRepo.findByBookingIdAndRequestKey(30L, "idem-pay-1")).thenReturn(Optional.of(created));
        assertThat(service.initiatePayment(30L, PaymentMethod.BANK_TRANSFER, "idem-pay-1").getId()).isEqualTo(77L);
        assertThatThrownBy(() -> service.initiatePayment(30L, PaymentMethod.CASH, "idem-pay-1"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getCode())
                .isEqualTo("IDEMPOTENCY_KEY_CONFLICT");

        // Confirm marks SUCCEEDED and populates transactionRef + paidAt
        when(paymentRepo.lockById(77L)).thenReturn(Optional.of(created));
        Payment confirmed = service.confirmPayment(77L, null);
        assertThat(confirmed.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(confirmed.getPaidAt()).isNotNull();
        assertThat(confirmed.getTransactionRef()).startsWith("BANK_TRANSFER-77-");

        // Succeeded payment cannot be cancelled
        assertThatThrownBy(() -> service.cancelPayment(77L))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getCode())
                .isEqualTo("PAYMENT_ALREADY_SUCCEEDED");
    }
}
