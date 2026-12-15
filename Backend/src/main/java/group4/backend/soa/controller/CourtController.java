package group4.backend.soa.controller;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.entity.Court;
import group4.backend.soa.entity.SportType;
import group4.backend.soa.enums.CourtStatus;
import group4.backend.soa.error.ApiErrorResponse;
import group4.backend.soa.error.ApiException;
import group4.backend.soa.error.Validators;
import group4.backend.soa.service.CourtSchedule;
import group4.backend.soa.service.CourtService;
import group4.backend.soa.service.SportTypeService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/courts")
@RequiredArgsConstructor
public class CourtController {
    private final CourtService courtService;
    private final SportTypeService sportTypeService;
    private final AccessRules access;

    @GetMapping
    public ResponseEntity<List<Court>> getCourtsByVenueId(@RequestParam(required = false) Long venueId) {
        var courts = venueId == null ? courtService.getAllCourts() : courtService.getCourtsByVenueId(venueId);
        return ResponseEntity.ok(courts.stream().filter(access::canSee).toList());
    }

    @GetMapping("/{id}")
    public ResponseEntity<Court> getCourtById(@PathVariable Long id) {
        Court court = courtService.getCourtById(id);
        access.requireVisible(court);
        return ResponseEntity.ok(court);
    }

    @PutMapping("/{id}")
    public ResponseEntity<Court> updateCourt(@PathVariable Long id, @RequestBody UpdateCourtInput input) {
        Court current = courtService.getCourtById(id);
        access.requireOwner(current.getVenue());
        Validators.validateCourt(current);
        Court patch = new Court();
        patch.setName(input.name);
        patch.setBasePricePerHour(input.basePricePerHour);
        patch.setStatus(input.status);
        patch.setTeamSize(input.teamSize);
        patch.setDescription(input.description);
        patch.setImageKey(input.imageKey);
        patch.setSurfaceType(input.surfaceType);
        patch.setWeekendPricePerHour(input.weekendPricePerHour);
        Validators.validateCourtOptionalMetadata(patch);
        if (input.sportType != null && input.sportType.getId() != null) {
            patch.setSportType(sportTypeService.getSportTypeById(input.sportType.getId()));
        } else {
            patch.setSportType(null);
        }
        if (input.teamSizePresent) {
            return ResponseEntity.ok(courtService.updateCourt(id, patch, true));
        }
        return ResponseEntity.ok(courtService.updateCourt(id, patch));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteCourt(@PathVariable Long id) {
        access.requireOwner(courtService.getCourtById(id).getVenue());
        courtService.deleteCourt(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{courtId}/availability")
    public ResponseEntity<Object> getAvailability(@PathVariable Long courtId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        access.requireVisible(courtService.getCourtById(courtId));
        return ResponseEntity.ok(courtService.getAvailability(courtId, date));
    }

    private static final String QUOTE_V1_SUNSET = "Wed, 30 Jun 2027 23:59:59 GMT";

    @GetMapping("/{courtId}/quote")
    public ResponseEntity<Object> getQuote(
            @PathVariable Long courtId,
            @RequestParam String start,
            @RequestParam String end,
            @RequestHeader(value = "X-API-Version", required = false) String apiVersion) {
        String version = (apiVersion == null || apiVersion.isBlank()) ? "1" : apiVersion.trim();
        if (!"1".equals(version) && !"2".equals(version)) {
            throw ApiException.badRequest(
                    "UNSUPPORTED_API_VERSION",
                    "Unsupported X-API-Version '" + version + "'. Supported versions for GET /courts/{courtId}/quote are: 1, 2.",
                    ApiErrorResponse.FieldError.of("X-API-Version", "UNSUPPORTED_VERSION",
                            "Supported versions are 1 and 2.", version)
            );
        }

        Court court = courtService.getCourtById(courtId);
        access.requireVisible(court);
        var parsedStart = CourtSchedule.parseTime("start", start);
        var parsedEnd = CourtSchedule.parseTime("end", end);
        Object rawQuote = courtService.getQuote(courtId, parsedStart, parsedEnd);

        if ("1".equals(version)) {
            return ResponseEntity.ok()
                    .header("X-API-Version-Served", "1")
                    .header("Deprecation", "true")
                    .header("Sunset", QUOTE_V1_SUNSET)
                    .header(HttpHeaders.LINK, "</api/v1/courts/" + courtId + "/quote>; rel=\"successor-version\"")
                    .body(rawQuote);
        }

        CourtService.Quote quote = (CourtService.Quote) rawQuote;
        String currency = (quote.currency() == null || quote.currency().isBlank()) ? "VND" : quote.currency();
        Money baseRate = toMoney(CourtSchedule.baseRateFor(court, parsedStart), currency);
        Money total = toMoney(quote.totalPrice(), currency);
        List<QuoteLineV2> lines = quote.lines() == null ? List.of() : quote.lines().stream()
                .map(line -> new QuoteLineV2(line.startTime(), line.endTime(), toMoney(line.amount(), currency)))
                .toList();
        QuoteV2 quoteV2 = new QuoteV2(
                "2",
                quote.courtId(),
                quote.startTime(),
                quote.endTime(),
                quote.durationMinutes(),
                CourtSchedule.ZONE.getId(),
                quote.available(),
                baseRate,
                total,
                lines
        );
        return ResponseEntity.ok()
                .header("X-API-Version-Served", "2")
                .body(quoteV2);
    }

    private static Money toMoney(BigDecimal value, String currency) {
        if (value == null) {
            return null;
        }
        return new Money(value.setScale(0, RoundingMode.HALF_UP).longValue(), currency);
    }

    public record Money(long amount, String currency) {}

    public record QuoteLineV2(String startTime, String endTime, Money price) {}

    public record QuoteV2(
            String apiVersion,
            String courtId,
            String startTime,
            String endTime,
            long durationMinutes,
            String timezone,
            boolean available,
            Money baseRate,
            Money total,
            List<QuoteLineV2> lines
    ) {}

    // Tracks explicit null assignment on teamSize when switching from a team sport to an individual sport.
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class UpdateCourtInput {
        public String name;
        public SportType sportType;
        public BigDecimal basePricePerHour;
        public CourtStatus status;
        public Integer teamSize;
        public boolean teamSizePresent;
        public String description;
        public String imageKey;
        public String surfaceType;
        public BigDecimal weekendPricePerHour;

        @JsonSetter("teamSize")
        public void setTeamSize(Integer teamSize) {
            this.teamSize = teamSize;
            this.teamSizePresent = true;
        }
    }
}
