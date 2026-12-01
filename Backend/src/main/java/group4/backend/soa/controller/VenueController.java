package group4.backend.soa.controller;

import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.error.ApiErrorResponse.FieldError;
import group4.backend.soa.error.ApiException;
import group4.backend.soa.service.UserService;
import group4.backend.soa.service.VenueService;
import group4.backend.soa.service.VenueSearch;
import group4.backend.soa.entity.Venue;
import group4.backend.soa.enums.VenueStatus;
import java.util.ArrayList;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.data.domain.Page;

@RestController
@RequestMapping("/venues")
@RequiredArgsConstructor
public class VenueController {
    private final VenueService venueService;
    private final VenueSearch venueSearch;
    private final UserService userService;
    private final AccessRules access;

    @GetMapping
    public ResponseEntity<Page<Venue>> getVenues(
            @ModelAttribute VenueSearch.Filters filters,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ResponseEntity.ok(venueSearch.search(filters, page, size));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Venue> getVenueById(@PathVariable Long id) {
        Venue venue = venueService.getVenueById(id);
        access.requireVisible(venue);
        return ResponseEntity.ok(venue);
    }

    @PostMapping
    public ResponseEntity<Venue> createVenue(@RequestBody Venue venue) {
        validateVenue(venue);
        venue.setId(null);
        venue.setName(venue.getName().strip());
        venue.setOwner(userService.getUserById(access.userId()));
        if (venue.getStatus() == null) {
            venue.setStatus(VenueStatus.ACTIVE);
        }
        if (venue.getImageKey() != null) {
            venue.setImageKey(venue.getImageKey().isBlank() ? null : venue.getImageKey().strip());
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(venueService.createVenue(venue));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Venue> updateVenue(@PathVariable Long id, @RequestBody Venue venue) {
        access.requireOwner(venueService.getVenueById(id));
        validateVenue(venue);
        venue.setName(venue.getName().strip());
        return ResponseEntity.ok(venueService.updateVenue(id, venue));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteVenue(@PathVariable Long id) {
        access.requireOwner(venueService.getVenueById(id));
        venueService.deleteVenue(id);
        return ResponseEntity.noContent().build();
    }

    private static void validateVenue(Venue venue) {
        var errors = new ArrayList<FieldError>();
        if (venue.getName() == null || venue.getName().isBlank()) {
            errors.add(FieldError.of("name", "NotBlank", "Venue name is required."));
        } else if (venue.getName().strip().length() > 255) {
            errors.add(FieldError.of("name", "Size", "Venue name must not exceed 255 characters."));
        }
        if (venue.getOpenTime() != null && venue.getCloseTime() != null
                && !venue.getCloseTime().isAfter(venue.getOpenTime())) {
            errors.add(FieldError.of("closeTime", "INVALID_TIME_RANGE",
                    "closeTime (" + venue.getCloseTime() + ") must be after openTime (" + venue.getOpenTime() + ").",
                    venue.getCloseTime().toString()));
        }
        if (venue.getImageKey() != null && venue.getImageKey().strip().length() > 64) {
            errors.add(FieldError.of("imageKey", "Size",
                    "imageKey must not exceed 64 characters.", venue.getImageKey()));
        }
        if (venue.getAmenities() != null) {
            if (venue.getAmenities().size() > 20) {
                errors.add(FieldError.of("amenities", "Size", "amenities must not contain more than 20 items."));
            } else {
                for (String item : venue.getAmenities()) {
                    if (item == null || !item.strip().matches("[A-Za-z0-9_-]{1,32}")) {
                        errors.add(FieldError.of("amenities", "Pattern",
                                "Each amenity key must be 1 to 32 characters matching [A-Za-z0-9_-].", item));
                        break;
                    }
                }
            }
        }
        if (!errors.isEmpty()) {
            throw ApiException.badRequest("VALIDATION_ERROR",
                    errors.size() == 1 ? errors.getFirst().message()
                            : "Venue validation failed for " + errors.size() + " field(s).",
                    errors);
        }
    }
}
