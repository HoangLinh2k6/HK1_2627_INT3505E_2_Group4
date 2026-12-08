package group4.backend.soa.ai.dto;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public record VoiceSearchAiResult(
        String transcript,
        String district,
        Long sportId,
        String sportCode,
        LocalDate targetDate,
        LocalTime startTime,
        Long maxPricePerHour,
        List<String> warnings
) {
}
