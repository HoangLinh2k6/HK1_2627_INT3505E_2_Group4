package group4.backend.soa.ai.client;

import group4.backend.soa.ai.dto.DamageAssessmentAiResult;
import group4.backend.soa.ai.dto.ReviewSummaryAiResult;
import group4.backend.soa.ai.dto.VoiceSearchAiResult;
import java.util.List;
import java.util.Map;

public interface AiProviderClient {
    VoiceSearchAiResult extractSearchFilters(
            byte[] audioBytes,
            String mimeType,
            List<Map<String, Object>> activeSportsCatalog
    );

    ReviewSummaryAiResult summarizeReviews(
            String venueName,
            List<Map<String, Object>> reviews
    );

    DamageAssessmentAiResult assessDamage(
            String equipmentName,
            byte[] checkInOverview,
            String checkInOverviewMime,
            byte[] checkOutOverview,
            String checkOutOverviewMime,
            byte[] checkInDetail,
            String checkInDetailMime,
            byte[] checkOutDetail,
            String checkOutDetailMime
    );
}
