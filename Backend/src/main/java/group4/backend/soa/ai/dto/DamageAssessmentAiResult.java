package group4.backend.soa.ai.dto;

import java.math.BigDecimal;
import java.util.List;

public record DamageAssessmentAiResult(
        String conditionStatus,
        int damageScore,
        BigDecimal confidence,
        List<FindingItem> findings,
        String recommendation,
        String modelName
) {
    public DamageAssessmentAiResult(
            String conditionStatus,
            int damageScore,
            BigDecimal confidence,
            List<FindingItem> findings,
            String recommendation
    ) {
        this(conditionStatus, damageScore, confidence, findings, recommendation, null);
    }

    public record FindingItem(
            String area,
            String severity,
            String description
    ) {
    }
}
