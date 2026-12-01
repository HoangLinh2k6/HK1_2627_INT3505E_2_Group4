package group4.backend.soa.controller;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.entity.Court;
import group4.backend.soa.entity.SportType;
import group4.backend.soa.enums.CourtStatus;
import group4.backend.soa.error.ApiErrorResponse.FieldError;
import group4.backend.soa.error.ApiException;
import group4.backend.soa.service.CourtSchedule;
import group4.backend.soa.service.CourtService;
import group4.backend.soa.service.SportTypeService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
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
        var errors = new ArrayList<FieldError>();
        if (input.name != null && input.name.isBlank()) {
            errors.add(FieldError.of("name", "NotBlank", "Court name must not be blank.", input.name));
        }
        validateCourtMetadata(input.teamSize, input.description, input.imageKey, errors);
        if (!errors.isEmpty()) {
            throw ApiException.badRequest("VALIDATION_ERROR",
                    errors.size() == 1 ? errors.getFirst().message()
                            : "Court update validation failed for " + errors.size() + " field(s).",
                    errors);
        }
        Court patch = new Court();
        patch.setName(input.name);
        patch.setBasePricePerHour(input.basePricePerHour);
        patch.setStatus(input.status);
        patch.setTeamSize(input.teamSize);
        patch.setDescription(input.description);
        patch.setImageKey(input.imageKey);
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

    static void validateCourtMetadata(Integer teamSize, String description, String imageKey, List<FieldError> errors) {
        if (teamSize != null && (teamSize <= 0 || teamSize > 50)) {
            errors.add(FieldError.of("teamSize", "Range", "teamSize must be between 1 and 50.", teamSize));
        }
        if (description != null && description.strip().length() > 2000) {
            errors.add(FieldError.of("description", "Size", "description must not exceed 2000 characters."));
        }
        if (imageKey != null && imageKey.strip().length() > 64) {
            errors.add(FieldError.of("imageKey", "Size", "imageKey must not exceed 64 characters.", imageKey));
        }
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

    @GetMapping("/{courtId}/quote")
    public ResponseEntity<Object> getQuote(@PathVariable Long courtId, @RequestParam String start, @RequestParam String end) {
        access.requireVisible(courtService.getCourtById(courtId));
        return ResponseEntity.ok(courtService.getQuote(courtId,
                CourtSchedule.parseTime("start", start), CourtSchedule.parseTime("end", end)));
    }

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

        @JsonSetter("teamSize")
        public void setTeamSize(Integer teamSize) {
            this.teamSize = teamSize;
            this.teamSizePresent = true;
        }
    }
}
