package group4.backend.soa;

import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.auth.AuthService;
import group4.backend.soa.auth.SecurityConfig;
import group4.backend.soa.controller.CourtController;
import group4.backend.soa.entity.Court;
import group4.backend.soa.entity.Venue;
import group4.backend.soa.enums.CourtStatus;
import group4.backend.soa.enums.VenueStatus;
import group4.backend.soa.error.GlobalExceptionHandler;
import group4.backend.soa.service.CourtService;
import group4.backend.soa.service.SportTypeService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CourtController.class)
@Import({SecurityConfig.class, AccessRules.class, GlobalExceptionHandler.class})
class QuoteVersioningApiTests {
    private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");

    @Autowired MockMvc mvc;
    @MockitoBean Clock clock;
    @MockitoBean AuthService authService;
    @MockitoBean CourtService courtService;
    @MockitoBean SportTypeService sportTypeService;

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(NOW);

        Venue venue = new Venue();
        venue.setId(5L);
        venue.setStatus(VenueStatus.ACTIVE);

        Court court = new Court();
        court.setId(12L);
        court.setVenue(venue);
        court.setStatus(CourtStatus.AVAILABLE);
        court.setBasePricePerHour(BigDecimal.valueOf(200_000));

        CourtService.Quote v1Quote = new CourtService.Quote(
                "12",
                "2030-01-02T10:00:00Z",
                "2030-01-02T11:00:00Z",
                60L,
                "VND",
                BigDecimal.valueOf(300_000),
                true,
                List.of(
                        new CourtService.QuoteLine("2030-01-02T10:00:00Z", "2030-01-02T10:30:00Z", BigDecimal.valueOf(150_000)),
                        new CourtService.QuoteLine("2030-01-02T10:30:00Z", "2030-01-02T11:00:00Z", BigDecimal.valueOf(150_000))
                )
        );

        when(courtService.getCourtById(12L)).thenReturn(court);
        when(courtService.getQuote(eq(12L), any(LocalDateTime.class), any(LocalDateTime.class))).thenReturn(v1Quote);
    }

    @Test
    void defaultQuoteServesV1BodyWithDeprecationHeaders() throws Exception {
        mvc.perform(get("/courts/12/quote")
                        .param("start", "2030-01-02T17:00:00+07:00")
                        .param("end", "2030-01-02T18:00:00+07:00"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-API-Version-Served", "1"))
                .andExpect(header().string("Deprecation", "true"))
                .andExpect(header().string("Sunset", "Wed, 30 Jun 2027 23:59:59 GMT"))
                .andExpect(header().string(HttpHeaders.LINK, "</api/v1/courts/12/quote>; rel=\"successor-version\""))
                .andExpect(jsonPath("$.courtId").value("12"))
                .andExpect(jsonPath("$.durationMinutes").value(60))
                .andExpect(jsonPath("$.currency").value("VND"))
                .andExpect(jsonPath("$.totalPrice").value(300000))
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.lines[0].amount").value(150000))
                .andExpect(jsonPath("$.apiVersion").doesNotExist());
    }

    @Test
    void quoteV2ReturnsMoneyObjectsAndTimezoneWithoutDeprecationHeaders() throws Exception {
        mvc.perform(get("/courts/12/quote")
                        .header("X-API-Version", "2")
                        .param("start", "2030-01-02T17:00:00+07:00")
                        .param("end", "2030-01-02T18:00:00+07:00"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-API-Version-Served", "2"))
                .andExpect(header().doesNotExist("Deprecation"))
                .andExpect(header().doesNotExist("Sunset"))
                .andExpect(header().doesNotExist(HttpHeaders.LINK))
                .andExpect(jsonPath("$.apiVersion").value("2"))
                .andExpect(jsonPath("$.courtId").value("12"))
                .andExpect(jsonPath("$.timezone").value("Asia/Ho_Chi_Minh"))
                .andExpect(jsonPath("$.durationMinutes").value(60))
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.baseRate.amount").value(200000))
                .andExpect(jsonPath("$.baseRate.currency").value("VND"))
                .andExpect(jsonPath("$.total.amount").value(300000))
                .andExpect(jsonPath("$.total.currency").value("VND"))
                .andExpect(jsonPath("$.lines[0].price.amount").value(150000))
                .andExpect(jsonPath("$.lines[0].price.currency").value("VND"));
    }

    @Test
    void unsupportedApiVersionReturns400ProblemJson() throws Exception {
        mvc.perform(get("/courts/12/quote")
                        .header("X-API-Version", "99")
                        .param("start", "2030-01-02T17:00:00+07:00")
                        .param("end", "2030-01-02T18:00:00+07:00"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_API_VERSION"))
                .andExpect(jsonPath("$.type").value("urn:keosan:problem:unsupported-api-version"))
                .andExpect(jsonPath("$.title").value("Bad Request"));
    }
}
