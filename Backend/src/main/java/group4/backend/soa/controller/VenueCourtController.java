package group4.backend.soa.controller;

import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.entity.Venue;
import group4.backend.soa.enums.CourtStatus;
import group4.backend.soa.error.Validators;
import group4.backend.soa.service.SportTypeService;
import group4.backend.soa.service.VenueService;
import group4.backend.soa.service.CourtService;
import group4.backend.soa.entity.Court;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import java.util.List;

@RestController
@RequestMapping("/venues/{venueId}/courts")
@RequiredArgsConstructor
public class VenueCourtController {
    private final CourtService courtService;
    private final VenueService venueService;
    private final SportTypeService sportTypeService;
    private final AccessRules access;

    @GetMapping
    public ResponseEntity<List<Court>> getCourtsByVenueId(@PathVariable Long venueId) {
        access.requireVisible(venueService.getVenueById(venueId));
        List<Court> courts = courtService.getCourtsByVenueId(venueId).stream().filter(access::canSee).toList();
        return ResponseEntity.ok(courts);
    }

    @PostMapping
    public ResponseEntity<Court> createCourt(@PathVariable Long venueId, @RequestBody Court court) {
        Venue venue = venueService.getVenueById(venueId);
        access.requireOwner(venue);
        Validators.validateCourt(court);
        Long sportTypeId = court.getSportType().getId();
        court.setSportType(sportTypeService.getSportTypeById(sportTypeId));
        court.setId(null);
        court.setName(court.getName().strip());
        if (court.getDescription() != null) {
            court.setDescription(court.getDescription().isBlank() ? null : court.getDescription().strip());
        }
        if (court.getImageKey() != null) {
            court.setImageKey(court.getImageKey().isBlank() ? null : court.getImageKey().strip());
        }
        if (court.getSurfaceType() != null) {
            court.setSurfaceType(court.getSurfaceType().isBlank() ? null : court.getSurfaceType().strip());
        }
        court.setVenue(venue);
        if (court.getStatus() == null) {
            court.setStatus(CourtStatus.AVAILABLE);
        }
        Court createdCourt = courtService.createCourt(court);
        return ResponseEntity.status(HttpStatus.CREATED).body(createdCourt);
    }
}
