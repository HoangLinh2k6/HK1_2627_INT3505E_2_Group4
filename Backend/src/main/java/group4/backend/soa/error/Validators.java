package group4.backend.soa.error;

import group4.backend.soa.error.ApiErrorResponse.FieldError;
import group4.backend.soa.controller.BookingController.Create;
import group4.backend.soa.entity.Court;
import group4.backend.soa.entity.SportType;
import group4.backend.soa.entity.Venue;
import java.math.BigDecimal;

import java.util.List;

import java.util.ArrayList;

public class Validators {
    public static final int DEFAULT_PAGE = 0;
    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;

    public static void validatePagination(int page, int size) {
        var errors = new ArrayList<FieldError>();
        if (page < 0) {
            errors.add(FieldError.of("page", "Min", "page must be greater than or equal to 0.", page));
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            errors.add(FieldError.of("size", "Range", "size must be between 1 and " + MAX_PAGE_SIZE + ".", size));
        }
        if (!errors.isEmpty()) {
            throw ApiException.badRequest("INVALID_PAGINATION",
                    errors.size() == 1 ? errors.getFirst().message()
                            : "Invalid pagination parameters: page must be >= 0 and size must be between 1 and " + MAX_PAGE_SIZE + ".",
                    errors);
        }
    }

    public static void validateBooking(Create input, String requestKey) {
        var errors = new ArrayList<FieldError>();
        if (input.court() == null || input.court().id() == null || input.court().id() <= 0) {
            errors.add(FieldError.of("court.id", "INVALID_COURT_ID",
                    "court.id is required and must be a positive integer.",
                    input.court() == null ? null : input.court().id()));
        }
        if (input.startTime() == null || input.startTime().isBlank()) {
            errors.add(FieldError.of("startTime", "REQUIRED",
                    "startTime is required (ISO-8601 date-time, e.g. 2030-01-02T17:00:00+07:00)."));
        }
        if (input.endTime() == null || input.endTime().isBlank()) {
            errors.add(FieldError.of("endTime", "REQUIRED",
                    "endTime is required (ISO-8601 date-time, e.g. 2030-01-02T18:00:00+07:00)."));
        }
        if (requestKey != null && !requestKey.matches("[A-Za-z0-9._:-]{1,64}")) {
            errors.add(FieldError.of("Idempotency-Key", "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key must be 1 to 64 characters matching [A-Za-z0-9._:-].", requestKey));
        }
        if (input.note() != null && input.note().strip().length() > 500) {
            errors.add(FieldError.of("note", "Size", "note must not exceed 500 characters."));
        }
        if (!errors.isEmpty()) {
            throw ApiException.badRequest("VALIDATION_ERROR",
                    errors.size() == 1 ? errors.getFirst().message()
                            : "Booking request has " + errors.size() + " invalid or missing field(s).",
                    errors);
        }
    }

    public static void validateCourt(Court court) {
        var errors = new ArrayList<FieldError>();
        if (court.getName() == null || court.getName().isBlank()) {
            errors.add(FieldError.of("name", "NotBlank", "Court name is required."));
        }
        if (court.getSportType() == null || court.getSportType().getId() == null || court.getSportType().getId() <= 0) {
            errors.add(FieldError.of("sportType.id", "REQUIRED",
                    "sportType.id is required and must be a positive integer.",
                    court.getSportType() == null ? null : court.getSportType().getId()));
        }
        validateCourtMetadata(
                court.getTeamSize(),
                court.getDescription(),
                court.getImageKey(),
                court.getSurfaceType(),
                court.getWeekendPricePerHour(),
                errors);
        if (!errors.isEmpty()) {
            throw ApiException.badRequest("VALIDATION_ERROR",
                    errors.size() == 1 ? errors.getFirst().message()
                            : "Court request has " + errors.size() + " invalid or missing field(s).",
                    errors);
        }
    }

    public static void validateSportType(SportType sportType) {
        if (sportType.getName() == null || sportType.getName().isBlank()) {
            String message = "Sport type name is required.";
            throw ApiException.badRequest("VALIDATION_ERROR", message,
                    FieldError.of("name", "NotBlank", message, sportType.getName()));
        }
    }

    public static void validateVenue(Venue venue) {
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
        if (venue.getLatitude() != null && (Double.isNaN(venue.getLatitude())
                || venue.getLatitude() < -90.0 || venue.getLatitude() > 90.0)) {
            errors.add(FieldError.of("latitude", "Range",
                    "latitude must be between -90.0 and 90.0.", venue.getLatitude()));
        }
        if (venue.getLongitude() != null && (Double.isNaN(venue.getLongitude())
                || venue.getLongitude() < -180.0 || venue.getLongitude() > 180.0)) {
            errors.add(FieldError.of("longitude", "Range",
                    "longitude must be between -180.0 and 180.0.", venue.getLongitude()));
        }
        if (venue.getDepositPercent() != null && (venue.getDepositPercent() < 0 || venue.getDepositPercent() > 100)) {
            errors.add(FieldError.of("depositPercent", "Range",
                    "depositPercent must be between 0 and 100.", venue.getDepositPercent()));
        }
        if (venue.getCancellationPolicy() != null && venue.getCancellationPolicy().strip().length() > 1000) {
            errors.add(FieldError.of("cancellationPolicy", "Size",
                    "cancellationPolicy must not exceed 1000 characters."));
        }
        if (!errors.isEmpty()) {
            throw ApiException.badRequest("VALIDATION_ERROR",
                    errors.size() == 1 ? errors.getFirst().message()
                            : "Venue validation failed for " + errors.size() + " field(s).",
                    errors);
        }
    }

    public static void validateCourtOptionalMetadata(Court court) {
        var errors = new ArrayList<FieldError>();
        validateCourtMetadata(
                court.getTeamSize(),
                court.getDescription(),
                court.getImageKey(),
                court.getSurfaceType(),
                court.getWeekendPricePerHour(),
                errors);
        if (!errors.isEmpty()) {
            throw ApiException.badRequest("VALIDATION_ERROR",
                    errors.size() == 1 ? errors.getFirst().message()
                            : "Court request has " + errors.size() + " invalid field(s).",
                    errors);
        }
    }

    private static void validateCourtMetadata(Integer teamSize, String description, String imageKey,
                                              String surfaceType, BigDecimal weekendPricePerHour,
                                              List<FieldError> errors) {
        if (teamSize != null && (teamSize <= 0 || teamSize > 50)) {
            errors.add(FieldError.of("teamSize", "Range", "teamSize must be between 1 and 50.", teamSize));
        }
        if (description != null && description.strip().length() > 2000) {
            errors.add(FieldError.of("description", "Size", "description must not exceed 2000 characters."));
        }
        if (imageKey != null && imageKey.strip().length() > 64) {
            errors.add(FieldError.of("imageKey", "Size", "imageKey must not exceed 64 characters.", imageKey));
        }
        if (surfaceType != null && surfaceType.strip().length() > 100) {
            errors.add(FieldError.of("surfaceType", "Size", "surfaceType must not exceed 100 characters.", surfaceType));
        }
        if (weekendPricePerHour != null && (weekendPricePerHour.signum() < 0
                || weekendPricePerHour.compareTo(BigDecimal.valueOf(100_000_000)) > 0
                || weekendPricePerHour.stripTrailingZeros().scale() > 0)) {
            errors.add(FieldError.of("weekendPricePerHour", "Range",
                    "weekendPricePerHour must be a whole integer between 0 and 100,000,000 VND.",
                    weekendPricePerHour));
        }
    }
}
