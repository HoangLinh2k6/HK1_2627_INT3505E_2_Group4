package group4.backend.soa.controller;

import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.error.ApiErrorResponse.FieldError;
import group4.backend.soa.error.ApiException;
import group4.backend.soa.error.Validators;
import group4.backend.soa.service.BookingService;
import group4.backend.soa.service.CourtSchedule;
import group4.backend.soa.service.UserService;
import group4.backend.soa.entity.Booking;
import group4.backend.soa.entity.Court;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

@RestController
@RequestMapping("/bookings")
@RequiredArgsConstructor
public class BookingController {
    private final BookingService bookingService;
    private final UserService userService;
    private final AccessRules access;

    @GetMapping("/{id}")
    public ResponseEntity<Booking> getBookingById(@PathVariable Long id) {
        Booking booking = bookingService.getBookingById(id);
        access.requireBookingAccess(booking);
        return ResponseEntity.ok(booking);
    }

    @PostMapping
    public ResponseEntity<Booking> createBooking(@RequestBody Create input,
            @RequestHeader(name = "Idempotency-Key", required = false) String requestKey) {
        Validators.validateBooking(input, requestKey);
        var booking = new Booking();
        var court = new Court();
        court.setId(input.court().id());
        booking.setStartTime(CourtSchedule.parseTime("startTime", input.startTime()));
        booking.setEndTime(CourtSchedule.parseTime("endTime", input.endTime()));
        booking.setUser(userService.getUserById(access.userId()));
        booking.setCourt(court);
        booking.setRequestKey(requestKey);
        if (input.note() != null && !input.note().isBlank()) {
            booking.setNote(input.note().strip());
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(bookingService.createBooking(booking));
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Create(CourtReference court, String startTime, String endTime, String note) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CourtReference(Long id) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Cancel(String reason) {}

    @RequestMapping(path = "/{id}/confirm", method = {RequestMethod.PATCH, RequestMethod.POST})
    public ResponseEntity<Void> confirmBooking(@PathVariable Long id) {
        access.requireBookingOwner(bookingService.getBookingById(id));
        bookingService.confirmBooking(id);
        return ResponseEntity.ok().build();
    }

    @RequestMapping(path = "/{id}/complete", method = {RequestMethod.PATCH, RequestMethod.POST})
    public ResponseEntity<Void> completeBooking(@PathVariable Long id) {
        access.requireBookingOwner(bookingService.getBookingById(id));
        bookingService.completeBooking(id);
        return ResponseEntity.ok().build();
    }

    @RequestMapping(path = "/{id}/cancel", method = {RequestMethod.PATCH, RequestMethod.POST})
    public ResponseEntity<Void> cancelBooking(@PathVariable Long id, @RequestBody(required = false) Cancel input) {
        access.requireBookingAccess(bookingService.getBookingById(id));
        if (input != null && input.reason() != null && input.reason().strip().length() > 300) {
            String message = "Cancel reason must not exceed 300 characters.";
            throw ApiException.badRequest("VALIDATION_ERROR", message,
                    FieldError.of("reason", "Size", message));
        }
        if (input != null && input.reason() != null && !input.reason().isBlank()) {
            bookingService.cancelBooking(id, input.reason().strip());
        } else {
            bookingService.cancelBooking(id);
        }
        return ResponseEntity.ok().build();
    }

}
