package group4.backend.soa.ai.service;

import group4.backend.soa.ai.client.AiProviderClient;
import group4.backend.soa.ai.config.AiProperties;
import group4.backend.soa.ai.dto.DamageAssessmentAiResult;
import group4.backend.soa.ai.dto.DamageAssessmentResponse;
import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.entity.EquipmentRental;
import group4.backend.soa.entity.RentalDamageAssessment;
import group4.backend.soa.entity.RentalPhoto;
import group4.backend.soa.enums.RentalPhotoAngle;
import group4.backend.soa.enums.RentalPhotoPhase;
import group4.backend.soa.error.AiServiceException;
import group4.backend.soa.error.ApiException;
import group4.backend.soa.repository.EquipmentRentalRepository;
import group4.backend.soa.repository.RentalDamageAssessmentRepository;
import group4.backend.soa.repository.RentalPhotoRepository;
import group4.backend.soa.service.RentalPhotoDownloader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
public class DamageAssessmentService {
    private static final Logger log = LoggerFactory.getLogger(DamageAssessmentService.class);
    private static final TypeReference<List<DamageAssessmentAiResult.FindingItem>> FINDINGS_LIST_TYPE = new TypeReference<>() {};

    private final EquipmentRentalRepository equipmentRentalRepository;
    private final RentalPhotoRepository rentalPhotoRepository;
    private final RentalDamageAssessmentRepository assessmentRepository;
    private final RentalPhotoDownloader photoDownloader;
    private final AiProviderClient aiProviderClient;
    private final AiProperties aiProperties;
    private final AccessRules accessRules;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public DamageAssessmentResponse getAssessment(Long rentalId) {
        requireAuthorizedRental(rentalId);
        RentalDamageAssessment assessment = assessmentRepository.findByRentalId(rentalId)
                .orElseThrow(() -> ApiException.notFound(
                        "DAMAGE_ASSESSMENT_NOT_FOUND",
                        "No damage assessment found for equipment rental #" + rentalId + "."
                ));
        return toResponse(assessment, true);
    }

    @Transactional
    public DamageAssessmentResponse assessDamage(Long rentalId, boolean force) {
        EquipmentRental rental = requireAuthorizedRental(rentalId);

        Optional<RentalDamageAssessment> existingOpt = assessmentRepository.findByRentalId(rentalId);
        if (!force && existingOpt.isPresent()) {
            return toResponse(existingOpt.get(), true);
        }

        List<RentalPhoto> photos = rentalPhotoRepository.findByRentalId(rentalId);
        Map<RentalPhotoPhase, Map<RentalPhotoAngle, RentalPhoto>> bySlot = new EnumMap<>(RentalPhotoPhase.class);
        for (RentalPhoto photo : photos) {
            if (photo.getPhase() != null && photo.getAngle() != null) {
                bySlot.computeIfAbsent(photo.getPhase(), ignored -> new EnumMap<>(RentalPhotoAngle.class))
                        .put(photo.getAngle(), photo);
            }
        }

        List<String> missingSlots = new ArrayList<>();
        RentalPhoto checkInOverview = findSlot(bySlot, RentalPhotoPhase.CHECK_IN, RentalPhotoAngle.OVERVIEW, missingSlots);
        RentalPhoto checkInDetail = findSlot(bySlot, RentalPhotoPhase.CHECK_IN, RentalPhotoAngle.DETAIL, missingSlots);
        RentalPhoto checkOutOverview = findSlot(bySlot, RentalPhotoPhase.CHECK_OUT, RentalPhotoAngle.OVERVIEW, missingSlots);
        RentalPhoto checkOutDetail = findSlot(bySlot, RentalPhotoPhase.CHECK_OUT, RentalPhotoAngle.DETAIL, missingSlots);

        if (!missingSlots.isEmpty()) {
            throw AiServiceException.unprocessableEntity(
                    "INCOMPLETE_RENTAL_PHOTOS",
                    "Cannot assess damage for equipment rental #" + rentalId
                            + " because required photo slot(s) are missing: " + String.join(", ", missingSlots) + "."
            );
        }

        RentalPhotoDownloader.DownloadedPhoto inOverview = photoDownloader.download(checkInOverview);
        RentalPhotoDownloader.DownloadedPhoto outOverview = photoDownloader.download(checkOutOverview);
        RentalPhotoDownloader.DownloadedPhoto inDetail = photoDownloader.download(checkInDetail);
        RentalPhotoDownloader.DownloadedPhoto outDetail = photoDownloader.download(checkOutDetail);

        String equipmentName = resolveEquipmentName(rental, rentalId);
        DamageAssessmentAiResult aiResult = aiProviderClient.assessDamage(
                equipmentName,
                inOverview.bytes(), inOverview.contentType(),
                outOverview.bytes(), outOverview.contentType(),
                inDetail.bytes(), inDetail.contentType(),
                outDetail.bytes(), outDetail.contentType()
        );

        String conditionStatus = normalizeConditionStatus(aiResult != null ? aiResult.conditionStatus() : null);
        int damageScore = clampScore(aiResult != null ? aiResult.damageScore() : 0);
        BigDecimal confidence = clampConfidence(aiResult != null ? aiResult.confidence() : null);
        List<DamageAssessmentAiResult.FindingItem> findings = (aiResult != null && aiResult.findings() != null)
                ? List.copyOf(aiResult.findings())
                : List.of();
        String recommendation = (aiResult != null && aiResult.recommendation() != null && !aiResult.recommendation().isBlank())
                ? aiResult.recommendation().trim()
                : "Vui lòng kiểm tra trực quan thêm nếu cần.";
        String modelName = (aiResult != null && aiResult.modelName() != null && !aiResult.modelName().isBlank())
                ? aiResult.modelName().trim()
                : resolveModelName();

        RentalDamageAssessment entity = existingOpt.orElseGet(RentalDamageAssessment::new);
        entity.setRentalId(rentalId);
        entity.setConditionStatus(conditionStatus);
        entity.setDamageScore(damageScore);
        entity.setConfidence(confidence);
        entity.setFindingsJson(writeFindings(findings));
        entity.setRecommendation(recommendation);
        entity.setModelName(modelName);
        entity.setCreatedAt(LocalDateTime.now());

        RentalDamageAssessment saved = assessmentRepository.save(entity);
        RentalDamageAssessment effective = saved != null ? saved : entity;
        return new DamageAssessmentResponse(
                effective.getId(),
                effective.getRentalId(),
                effective.getConditionStatus(),
                effective.getDamageScore(),
                effective.getConfidence(),
                findings,
                effective.getRecommendation(),
                effective.getModelName(),
                false,
                effective.getCreatedAt()
        );
    }

    private EquipmentRental requireAuthorizedRental(Long rentalId) {
        EquipmentRental rental = equipmentRentalRepository.findWithDetailsById(rentalId)
                .orElseThrow(() -> AccessRules.notFound("Equipment rental", rentalId));
        var venue = rental.getAsset() != null ? rental.getAsset().getVenue() : null;
        accessRules.requireOwnerOrAdmin(venue, "Equipment rental", rentalId);
        return rental;
    }

    private static RentalPhoto findSlot(
            Map<RentalPhotoPhase, Map<RentalPhotoAngle, RentalPhoto>> bySlot,
            RentalPhotoPhase phase,
            RentalPhotoAngle angle,
            List<String> missingSlots
    ) {
        Map<RentalPhotoAngle, RentalPhoto> angles = bySlot.get(phase);
        RentalPhoto photo = angles != null ? angles.get(angle) : null;
        if (photo == null) {
            missingSlots.add(phase.name() + "_" + angle.name());
        }
        return photo;
    }

    private DamageAssessmentResponse toResponse(RentalDamageAssessment entity, boolean cached) {
        return new DamageAssessmentResponse(
                entity.getId(),
                entity.getRentalId(),
                entity.getConditionStatus(),
                entity.getDamageScore(),
                entity.getConfidence(),
                readFindings(entity.getFindingsJson()),
                entity.getRecommendation(),
                entity.getModelName(),
                cached,
                entity.getCreatedAt()
        );
    }

    private List<DamageAssessmentAiResult.FindingItem> readFindings(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<DamageAssessmentAiResult.FindingItem> parsed = objectMapper.readValue(json, FINDINGS_LIST_TYPE);
            return parsed != null ? List.copyOf(parsed) : List.of();
        } catch (JacksonException ex) {
            log.warn("Failed to parse stored damage assessment findings JSON: {}", ex.getMessage());
            return List.of();
        }
    }

    private String writeFindings(List<DamageAssessmentAiResult.FindingItem> findings) {
        try {
            return objectMapper.writeValueAsString(findings);
        } catch (JacksonException ex) {
            throw AiServiceException.unprocessableEntity("AI_SERIALIZATION_ERROR", "Failed to serialize damage assessment findings.");
        }
    }

    private String resolveModelName() {
        String provider = aiProperties.getProvider();
        if ("live".equalsIgnoreCase(provider)) {
            return resolveGeminiModelName();
        }
        if ("hybrid".equalsIgnoreCase(provider)) {
            if ("live".equalsIgnoreCase(aiProperties.getCv().getFallbackProvider())) {
                return resolveGeminiModelName();
            }
            return "stub";
        }
        return "stub";
    }

    private String resolveGeminiModelName() {
        String model = aiProperties.getGemini().getModel();
        return (model == null || model.isBlank()) ? "gemini-3.5-flash-lite" : model.trim();
    }

    private static String resolveEquipmentName(EquipmentRental rental, Long rentalId) {
        if (rental.getAddonOrder() != null && rental.getAddonOrder().getItemName() != null
                && !rental.getAddonOrder().getItemName().isBlank()) {
            return rental.getAddonOrder().getItemName().trim();
        }
        if (rental.getAsset() != null && rental.getAsset().getCode() != null && !rental.getAsset().getCode().isBlank()) {
            return rental.getAsset().getCode().trim();
        }
        return "Equipment #" + rentalId;
    }

    private static String normalizeConditionStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return "INTACT";
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        return switch (upper) {
            case "INTACT", "MINOR_WEAR", "DAMAGED", "SEVERE_DAMAGE" -> upper;
            default -> "MINOR_WEAR";
        };
    }

    private static int clampScore(int score) {
        return Math.max(0, Math.min(100, score));
    }

    private static BigDecimal clampConfidence(BigDecimal value) {
        if (value == null) {
            return new BigDecimal("0.50");
        }
        BigDecimal clamped = value.max(BigDecimal.ZERO).min(BigDecimal.ONE);
        return clamped.setScale(2, RoundingMode.HALF_UP);
    }
}
