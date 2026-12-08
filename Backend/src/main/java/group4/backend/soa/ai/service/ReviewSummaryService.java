package group4.backend.soa.ai.service;

import group4.backend.soa.ai.client.AiProviderClient;
import group4.backend.soa.ai.dto.ReviewSummaryAiResult;
import group4.backend.soa.ai.dto.ReviewSummaryResponse;
import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.entity.Review;
import group4.backend.soa.entity.Venue;
import group4.backend.soa.entity.VenueReviewSummary;
import group4.backend.soa.enums.VenueStatus;
import group4.backend.soa.error.AiServiceException;
import group4.backend.soa.repository.ReviewRepository;
import group4.backend.soa.repository.VenueRepository;
import group4.backend.soa.repository.VenueReviewSummaryRepository;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class ReviewSummaryService {
    public static final int MIN_REQUIRED_REVIEWS = 3;
    private static final Logger log = LoggerFactory.getLogger(ReviewSummaryService.class);
    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};

    private final VenueRepository venueRepository;
    private final ReviewRepository reviewRepository;
    private final VenueReviewSummaryRepository summaryRepository;
    private final AiProviderClient aiProviderClient;
    private final AccessRules accessRules;
    private final ObjectMapper objectMapper;

    @Transactional
    public ReviewSummaryResponse getVenueReviewSummary(Long venueId) {
        Venue venue = venueRepository.findById(venueId)
                .orElseThrow(() -> AccessRules.notFound("Venue", venueId));
        if (venue.getStatus() != null && venue.getStatus() != VenueStatus.ACTIVE && !accessRules.owns(venue)) {
            throw AccessRules.notFound("Venue", venueId);
        }

        long reviewCount = reviewRepository.countByVenueId(venueId);
        LocalDateTime currentLastReviewAt = reviewRepository.findLastReviewAtByVenueId(venueId);

        if (reviewCount < MIN_REQUIRED_REVIEWS) {
            return new ReviewSummaryResponse(
                    venueId,
                    "INSUFFICIENT_DATA",
                    false,
                    false,
                    reviewCount,
                    MIN_REQUIRED_REVIEWS,
                    null,
                    List.of(),
                    List.of(),
                    "NEUTRAL",
                    null
            );
        }

        Optional<VenueReviewSummary> existingOpt = summaryRepository.findById(venueId);
        if (existingOpt.isPresent()) {
            VenueReviewSummary cached = existingOpt.get();
            if (cached.getReviewCountSnapshot() == reviewCount
                    && Objects.equals(cached.getLastReviewAt(), currentLastReviewAt)) {
                return toResponse(cached, reviewCount, true, false);
            }
        }

        List<Review> latestReviews = reviewRepository.findTop30ByVenueIdOrderByCreatedAtDesc(venueId);
        List<Map<String, Object>> reviewPayload = latestReviews.stream()
                .map(review -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("rating", review.getRating());
                    item.put("comment", review.getComment() != null ? review.getComment() : "");
                    if (review.getCreatedAt() != null) {
                        item.put("createdAt", review.getCreatedAt().toString());
                    }
                    return item;
                })
                .toList();

        ReviewSummaryAiResult aiResult;
        try {
            aiResult = aiProviderClient.summarizeReviews(venue.getName(), reviewPayload);
        } catch (AiServiceException ex) {
            if (existingOpt.isPresent()) {
                log.warn("AI review summarization failed for venue #{}; serving stale cached summary: {}",
                        venueId, ex.getCode());
                return toResponse(existingOpt.get(), reviewCount, true, true);
            }
            throw ex;
        }

        List<String> pros = sanitizeList(aiResult != null ? aiResult.pros() : null);
        List<String> cons = sanitizeList(aiResult != null ? aiResult.cons() : null);
        String summaryText = (aiResult != null && aiResult.summaryText() != null && !aiResult.summaryText().isBlank())
                ? aiResult.summaryText().trim()
                : "Chưa có tóm tắt chi tiết.";
        String sentiment = normalizeSentiment(aiResult != null ? aiResult.sentiment() : null);

        VenueReviewSummary entity = existingOpt.orElseGet(VenueReviewSummary::new);
        entity.setVenueId(venueId);
        entity.setSummaryText(summaryText);
        entity.setProsJson(writeJson(pros));
        entity.setConsJson(writeJson(cons));
        entity.setSentiment(sentiment);
        entity.setReviewCountSnapshot((int) reviewCount);
        entity.setLastReviewAt(currentLastReviewAt);
        LocalDateTime now = LocalDateTime.now();
        if (entity.getCreatedAt() == null) {
            entity.setCreatedAt(now);
        }
        entity.setUpdatedAt(now);

        VenueReviewSummary saved = summaryRepository.save(entity);
        VenueReviewSummary effective = saved != null ? saved : entity;
        return new ReviewSummaryResponse(
                venueId,
                "READY",
                false,
                false,
                reviewCount,
                MIN_REQUIRED_REVIEWS,
                effective.getSummaryText(),
                pros,
                cons,
                effective.getSentiment(),
                effective.getUpdatedAt()
        );
    }

    private ReviewSummaryResponse toResponse(
            VenueReviewSummary entity,
            long currentReviewCount,
            boolean cached,
            boolean stale
    ) {
        return new ReviewSummaryResponse(
                entity.getVenueId(),
                "READY",
                cached,
                stale,
                currentReviewCount,
                MIN_REQUIRED_REVIEWS,
                entity.getSummaryText(),
                readStringList(entity.getProsJson()),
                readStringList(entity.getConsJson()),
                entity.getSentiment(),
                entity.getUpdatedAt()
        );
    }

    private List<String> readStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> parsed = objectMapper.readValue(json, STRING_LIST_TYPE);
            return parsed != null ? List.copyOf(parsed) : List.of();
        } catch (JacksonException ex) {
            log.warn("Failed to parse cached review summary JSON list: {}", ex.getMessage());
            return List.of();
        }
    }

    private String writeJson(List<String> items) {
        try {
            return objectMapper.writeValueAsString(items);
        } catch (JacksonException ex) {
            throw AiServiceException.unprocessableEntity("AI_SERIALIZATION_ERROR", "Failed to serialize review summary.");
        }
    }

    private static List<String> sanitizeList(List<String> items) {
        if (items == null) {
            return List.of();
        }
        return items.stream()
                .filter(item -> item != null && !item.isBlank())
                .map(String::trim)
                .toList();
    }

    private static String normalizeSentiment(String raw) {
        if (raw == null || raw.isBlank()) {
            return "NEUTRAL";
        }
        String upper = raw.trim().toUpperCase();
        return switch (upper) {
            case "POSITIVE", "NEUTRAL", "NEGATIVE", "MIXED" -> upper;
            default -> "NEUTRAL";
        };
    }
}
