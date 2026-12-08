package group4.backend.soa.ai.dto;

import java.util.List;

public record ReviewSummaryAiResult(
        String summaryText,
        List<String> pros,
        List<String> cons,
        String sentiment,
        int analyzedCount
) {
}
