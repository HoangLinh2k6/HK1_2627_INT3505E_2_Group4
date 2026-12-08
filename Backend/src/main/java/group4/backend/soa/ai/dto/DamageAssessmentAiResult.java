package group4.backend.soa.ai.dto;

import java.math.BigDecimal;
import java.util.List;

public record DamageAssessmentAiResult(
        String conditionStatus,
        int damageScore,
        BigDecimal confidence,
        List<FindingItem> findings,
        String recommendation
) {
    public record FindingItem(
            String area,
            String severity,
            String description
    ) {
    }
}
