package group4.backend.soa.ai.client;

import group4.backend.soa.ai.dto.DamageAssessmentAiResult;
import group4.backend.soa.ai.dto.ReviewSummaryAiResult;
import group4.backend.soa.ai.dto.VoiceSearchAiResult;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

public class StubAiProviderClient implements AiProviderClient {

    @Override
    public VoiceSearchAiResult extractSearchFilters(
            byte[] audioBytes,
            String mimeType,
            List<Map<String, Object>> activeSportsCatalog
    ) {
        Long sportId = 1L;
        String sportCode = "BADMINTON";
        if (activeSportsCatalog != null && !activeSportsCatalog.isEmpty()) {
            Map<String, Object> first = activeSportsCatalog.getFirst();
            Object idValue = first.get("id");
            if (idValue instanceof Number num) {
                sportId = num.longValue();
            }
            Object codeValue = first.get("code");
            if (codeValue instanceof String code && !code.isBlank()) {
                sportCode = code;
            }
        }
        return new VoiceSearchAiResult(
                "Tìm sân cầu lông ở quận Cầu Giấy tối nay lúc 19 giờ giá dưới 200 nghìn",
                "Cầu Giấy",
                sportId,
                sportCode,
                LocalDate.now(),
                LocalTime.of(19, 0),
                200_000L,
                List.of()
        );
    }

    @Override
    public ReviewSummaryAiResult summarizeReviews(String venueName, List<Map<String, Object>> reviews) {
        String safeName = (venueName == null || venueName.isBlank()) ? "Cơ sở thể thao" : venueName.trim();
        int count = reviews != null ? reviews.size() : 0;
        return new ReviewSummaryAiResult(
                safeName + " được người chơi đánh giá tích cực về mặt sân sạch đẹp, ánh sáng tốt và nhân viên hỗ trợ nhiệt tình.",
                List.of(
                        "Mặt sân bằng phẳng, vệ sinh sạch sẽ",
                        "Hệ thống đèn chiếu sáng đạt chuẩn thi đấu",
                        "Nhân viên nhiệt tình, bãi đỗ xe rộng rãi"
                ),
                List.of(
                        "Giờ cao điểm buổi tối thường nhanh hết sân",
                        "Khu vực thay đồ đôi lúc hơi đông vào cuối tuần"
                ),
                "POSITIVE",
                count
        );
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
        String safeEquipment = (equipmentName == null || equipmentName.isBlank()) ? "Dụng cụ thể thao" : equipmentName.trim();
        return new DamageAssessmentAiResult(
                "INTACT",
                8,
                new BigDecimal("0.92"),
                List.of(new DamageAssessmentAiResult.FindingItem(
                        "Tổng thể thân thiết bị",
                        "LOW",
                        safeEquipment + " không xuất hiện vết nứt, biến dạng hay hư hại mới so với ảnh bàn giao ban đầu."
                )),
                "Thiết bị ở tình trạng nguyên vẹn, đủ điều kiện xác nhận trả đồ và hoàn cọc."
        );
    }
}
