package group4.backend.soa.ai.client;

import group4.backend.soa.ai.dto.DamageAssessmentAiResult;
import group4.backend.soa.ai.dto.ReviewSummaryAiResult;
import group4.backend.soa.ai.dto.VoiceSearchAiResult;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class HybridAiProviderClient implements AiProviderClient {
    private static final Logger log = LoggerFactory.getLogger(HybridAiProviderClient.class);

    private final CvDamageClient cvDamageClient;
    private final AiProviderClient fallbackClient;
    private final BigDecimal confidenceThreshold;

    public HybridAiProviderClient(
            CvDamageClient cvDamageClient,
            AiProviderClient fallbackClient,
            BigDecimal confidenceThreshold
    ) {
        this.cvDamageClient = cvDamageClient;
        this.fallbackClient = fallbackClient;
        this.confidenceThreshold = confidenceThreshold != null ? confidenceThreshold : new BigDecimal("0.75");
    }

    @Override
    public VoiceSearchAiResult extractSearchFilters(
            byte[] audioBytes,
            String mimeType,
            List<Map<String, Object>> activeSportsCatalog
    ) {
        return fallbackClient.extractSearchFilters(audioBytes, mimeType, activeSportsCatalog);
    }

    @Override
    public ReviewSummaryAiResult summarizeReviews(String venueName, List<Map<String, Object>> reviews) {
        return fallbackClient.summarizeReviews(venueName, reviews);
    }

    @Override
    public DamageAssessmentAiResult assessDamage(
            String equipmentName,
            byte[] checkInOverview,
            String checkInOverviewMime,
            byte[] checkOutOverview,
            String checkOutOverviewMime,
            byte[] checkInDetail,
            String checkInDetailMime,
            byte[] checkOutDetail,
            String checkOutDetailMime
    ) {
        try {
            DamageAssessmentAiResult cvResult = cvDamageClient.assessDamage(
                    equipmentName,
                    checkInOverview,
                    checkInOverviewMime,
                    checkOutOverview,
                    checkOutOverviewMime,
                    checkInDetail,
                    checkInDetailMime,
                    checkOutDetail,
                    checkOutDetailMime
            );
            if (cvResult != null
                    && cvResult.confidence() != null
                    && cvResult.confidence().compareTo(confidenceThreshold) >= 0) {
                String modelName = (cvResult.modelName() == null || cvResult.modelName().isBlank())
                        ? CvDamageClient.DEFAULT_MODEL_NAME
                        : cvResult.modelName();
                return new DamageAssessmentAiResult(
                        cvResult.conditionStatus(),
                        cvResult.damageScore(),
                        cvResult.confidence(),
                        cvResult.findings(),
                        cvResult.recommendation(),
                        modelName
                );
            }
            log.warn("CV damage assessment fallback triggered: reason=low_confidence, confidence={}, threshold={}, equipment={}",
                    cvResult != null ? cvResult.confidence() : null, confidenceThreshold, equipmentName);
        } catch (RuntimeException ex) {
            log.warn("CV damage assessment fallback triggered: reason=cv_unavailable, equipment={}, error={}",
                    equipmentName, ex.getMessage());
        }

        return fallbackClient.assessDamage(
                equipmentName,
                checkInOverview,
                checkInOverviewMime,
                checkOutOverview,
                checkOutOverviewMime,
                checkInDetail,
                checkInDetailMime,
                checkOutDetail,
                checkOutDetailMime
        );
    }
}
