package group4.backend.soa.ai.dto;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public record VoiceSearchResponse(
        String transcript,
        Filters filters,
        List<String> warnings
) {
    public record Filters(
            String q,
            String district,
            Long sportId,
            Long sportTypeId,
            String sportCode,
            LocalDate targetDate,
            LocalDate date,
            LocalTime startTime,
            LocalTime from,
            Long maxPricePerHour,
            Long maxPrice
    ) {
    }
}
