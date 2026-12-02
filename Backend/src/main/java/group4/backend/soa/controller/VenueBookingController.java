package group4.backend.soa.controller;

import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.service.VenueService;
import group4.backend.soa.entity.Booking;
import group4.backend.soa.service.BookingService;
import group4.backend.soa.error.Validators;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/venues/{venueId}/bookings")
@RequiredArgsConstructor
public class VenueBookingController {
    private final BookingService bookingService;
    private final VenueService venueService;
    private final AccessRules access;

    @GetMapping
    public ResponseEntity<Page<Booking>> getVenueBookings(
            @PathVariable Long venueId,
            @PageableDefault(
                page = Validators.DEFAULT_PAGE,
                size = Validators.DEFAULT_PAGE_SIZE
            ) Pageable pageable) {
        access.requireOwner(venueService.getVenueById(venueId));
        return ResponseEntity.ok(bookingService.getBookingsByVenueId(venueId, pageable));
    }
}
