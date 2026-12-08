package group4.backend.soa.ai.dto;

import java.time.LocalDateTime;
import java.util.List;

public record ReviewSummaryResponse(
        Long venueId,
        String status,
        boolean cached,
        boolean stale,
        long reviewCount,
        int minRequiredReviews,
        String summaryText,
        List<String> pros,
        List<String> cons,
        String sentiment,
        LocalDateTime updatedAt
) {
}
