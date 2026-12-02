package group4.backend.soa.controller;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.entity.Court;
import group4.backend.soa.entity.SportType;
import group4.backend.soa.enums.CourtStatus;
import group4.backend.soa.error.Validators;
import group4.backend.soa.service.CourtSchedule;
import group4.backend.soa.service.CourtService;
import group4.backend.soa.service.SportTypeService;
import java.math.BigDecimal;
import java.time.LocalDate;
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
        Validators.validateCourt(current);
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
