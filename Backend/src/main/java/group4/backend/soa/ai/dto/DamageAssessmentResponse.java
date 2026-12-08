package group4.backend.soa.ai.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record DamageAssessmentResponse(
        Long id,
        Long rentalId,
        String conditionStatus,
        int damageScore,
        BigDecimal confidence,
        List<DamageAssessmentAiResult.FindingItem> findings,
        String recommendation,
        String modelName,
        boolean cached,
        LocalDateTime assessedAt
) {
}
