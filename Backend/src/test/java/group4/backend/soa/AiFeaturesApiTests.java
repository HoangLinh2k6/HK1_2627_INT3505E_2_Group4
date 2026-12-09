package group4.backend.soa;

import group4.backend.soa.ai.client.AiProviderClient;
import group4.backend.soa.ai.config.AiProperties;
import group4.backend.soa.ai.controller.DamageAssessmentController;
import group4.backend.soa.ai.controller.ReviewSummaryController;
import group4.backend.soa.ai.controller.VoiceSearchController;
import group4.backend.soa.ai.dto.DamageAssessmentAiResult;
import group4.backend.soa.ai.dto.ReviewSummaryAiResult;
import group4.backend.soa.ai.dto.VoiceSearchAiResult;
import group4.backend.soa.ai.service.DamageAssessmentService;
import group4.backend.soa.ai.service.ReviewSummaryService;
import group4.backend.soa.ai.service.VoiceSearchService;
import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.auth.AuthPrincipal;
import group4.backend.soa.auth.AuthService;
import group4.backend.soa.auth.SecurityConfig;
import group4.backend.soa.config.RequestLoggingFilter;
import group4.backend.soa.controller.HealthController;
import group4.backend.soa.entity.AddonOrder;
import group4.backend.soa.entity.EquipmentAsset;
import group4.backend.soa.entity.EquipmentRental;
import group4.backend.soa.entity.RentalDamageAssessment;
import group4.backend.soa.entity.RentalPhoto;
import group4.backend.soa.entity.Review;
import group4.backend.soa.entity.SportType;
import group4.backend.soa.entity.User;
import group4.backend.soa.entity.Venue;
import group4.backend.soa.entity.VenueReviewSummary;
import group4.backend.soa.enums.RentalPhotoAngle;
import group4.backend.soa.enums.RentalPhotoPhase;
import group4.backend.soa.enums.Role;
import group4.backend.soa.enums.VenueStatus;
import group4.backend.soa.error.AiServiceException;
import group4.backend.soa.error.GlobalExceptionHandler;
import group4.backend.soa.repository.EquipmentRentalRepository;
import group4.backend.soa.repository.RentalDamageAssessmentRepository;
import group4.backend.soa.repository.RentalPhotoRepository;
import group4.backend.soa.repository.ReviewRepository;
import group4.backend.soa.repository.SportTypeRepository;
import group4.backend.soa.repository.VenueRepository;
import group4.backend.soa.repository.VenueReviewSummaryRepository;
import group4.backend.soa.service.RentalPhotoDownloader;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({
        VoiceSearchController.class,
        ReviewSummaryController.class,
        DamageAssessmentController.class,
        HealthController.class
})
@Import({
        SecurityConfig.class,
        AccessRules.class,
        GlobalExceptionHandler.class,
        RequestLoggingFilter.class,
        AiProperties.class,
        VoiceSearchService.class,
        ReviewSummaryService.class,
        DamageAssessmentService.class
})
@TestPropertySource(properties = {
        "app.ai.provider=stub",
        "app.ai.gemini.model=gemini-3.5-flash-lite"
})
class AiFeaturesApiTests {
    private static final Instant NOW = Instant.parse("2026-12-08T10:00:00Z");

    @Autowired MockMvc mvc;
    @MockitoBean Clock clock;
    @MockitoBean AuthService authService;
    @MockitoBean AiProviderClient aiProviderClient;
    @MockitoBean SportTypeRepository sportTypeRepository;
    @MockitoBean VenueRepository venueRepository;
    @MockitoBean ReviewRepository reviewRepository;
    @MockitoBean VenueReviewSummaryRepository summaryRepository;
    @MockitoBean EquipmentRentalRepository equipmentRentalRepository;
    @MockitoBean RentalPhotoRepository rentalPhotoRepository;
    @MockitoBean RentalDamageAssessmentRepository assessmentRepository;
    @MockitoBean RentalPhotoDownloader photoDownloader;

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(NOW);
        when(authService.authenticate("customer")).thenReturn(Optional.of(new AuthPrincipal(1L, Role.CUSTOMER, 1L)));
        when(authService.authenticate("owner")).thenReturn(Optional.of(new AuthPrincipal(2L, Role.OWNER, 2L)));
        when(authService.authenticate("other-owner")).thenReturn(Optional.of(new AuthPrincipal(99L, Role.OWNER, 99L)));
        when(authService.authenticate("admin")).thenReturn(Optional.of(new AuthPrincipal(3L, Role.ADMIN, 3L)));
    }

    // ==================== 0. HEALTH PROBE ====================

    @Test
    void healthEndpointIsPublicAndReturnsStatusUpWithoutSecrets() throws Exception {
        mvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.aiProvider").value("stub"));
    }

    // ==================== 1. VOICE SEARCH ====================

    @Test
    void voiceSearchHappyPathExtractsFiltersAndStripsCodecParam() throws Exception {
        SportType badminton = new SportType();
        badminton.setId(1L);
        badminton.setName("Cầu lông");
        when(sportTypeRepository.findAll()).thenReturn(List.of(badminton));

        when(aiProviderClient.extractSearchFilters(any(), eq("audio/webm"), anyList()))
                .thenReturn(new VoiceSearchAiResult(
                        "Tìm sân cầu lông ở quận Cầu Giấy tối nay 19 giờ dưới 200k",
                        "Cầu Giấy",
                        1L,
                        "CAU_LONG",
                        LocalDate.of(2026, 12, 8),
                        LocalTime.of(19, 0),
                        200_000L,
                        List.of()
                ));

        MockMultipartFile audio = new MockMultipartFile(
                "audio", "voice.webm", "audio/webm;codecs=opus", new byte[] {1, 2, 3, 4});

        mvc.perform(multipart("/ai/voice-search").file(audio))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transcript").value(containsString("Cầu Giấy")))
                .andExpect(jsonPath("$.filters.district").value("Cầu Giấy"))
                .andExpect(jsonPath("$.filters.sportId").value(1))
                .andExpect(jsonPath("$.filters.sportTypeId").value(1))
                .andExpect(jsonPath("$.filters.sportCode").value("CAU_LONG"))
                .andExpect(jsonPath("$.filters.targetDate").value("2026-12-08"))
                .andExpect(jsonPath("$.filters.date").value("2026-12-08"))
                .andExpect(jsonPath("$.filters.maxPricePerHour").value(200000))
                .andExpect(jsonPath("$.filters.maxPrice").value(200000))
                .andExpect(jsonPath("$.warnings.length()").value(0));
    }

    @Test
    void voiceSearchValidationRejectsMissingEmptyInvalidMimeAndOversizedAudio() throws Exception {
        // Missing audio part
        mvc.perform(multipart("/ai/voice-search"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("MISSING_PART"));

        // Empty audio file
        MockMultipartFile empty = new MockMultipartFile("audio", "empty.webm", "audio/webm", new byte[0]);
        mvc.perform(multipart("/ai/voice-search").file(empty))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("EMPTY_AUDIO_FILE"));

        // Unsupported MIME type
        MockMultipartFile badMime = new MockMultipartFile("audio", "note.txt", "text/plain", new byte[] {1, 2});
        mvc.perform(multipart("/ai/voice-search").file(badMime))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_AUDIO_TYPE"));

        // Oversized audio (> 5 MiB)
        MockMultipartFile oversized = new MockMultipartFile(
                "audio", "big.webm", "audio/webm", new byte[(int) VoiceSearchService.MAX_AUDIO_BYTES + 1]);
        mvc.perform(multipart("/ai/voice-search").file(oversized))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("AUDIO_FILE_TOO_LARGE"));
    }

    @Test
    void voiceSearchSanitizesUnknownSportIdAndNegativePriceWithWarnings() throws Exception {
        SportType badminton = new SportType();
        badminton.setId(1L);
        badminton.setName("Cầu lông");
        when(sportTypeRepository.findAll()).thenReturn(List.of(badminton));

        when(aiProviderClient.extractSearchFilters(any(), eq("audio/wav"), anyList()))
                .thenReturn(new VoiceSearchAiResult(
                        "Tìm sân khúc côn cầu",
                        "Hoàn Kiếm",
                        999L,
                        "ICE_HOCKEY",
                        null,
                        null,
                        -50_000L,
                        List.of()
                ));

        MockMultipartFile audio = new MockMultipartFile("audio", "voice.wav", "audio/wav", new byte[] {5, 6, 7});

        mvc.perform(multipart("/ai/voice-search").file(audio))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.filters.sportId").value(nullValue()))
                .andExpect(jsonPath("$.filters.sportCode").value(nullValue()))
                .andExpect(jsonPath("$.filters.maxPricePerHour").value(nullValue()))
                .andExpect(jsonPath("$.warnings", hasItem(containsString("999"))))
                .andExpect(jsonPath("$.warnings", hasItem(containsString("Negative maxPricePerHour"))));
    }

    @Test
    void voiceSearchReturns503ProblemWhenAiProviderUnavailable() throws Exception {
        when(sportTypeRepository.findAll()).thenReturn(List.of());
        when(aiProviderClient.extractSearchFilters(any(), any(), anyList()))
                .thenThrow(AiServiceException.serviceUnavailable("AI_PROVIDER_UNAVAILABLE", "AI is down"));

        MockMultipartFile audio = new MockMultipartFile("audio", "voice.mp3", "audio/mpeg", new byte[] {1, 2});

        mvc.perform(multipart("/ai/voice-search").file(audio))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.code").value("AI_PROVIDER_UNAVAILABLE"));
    }

    // ==================== 2. REVIEW SUMMARY ====================

    @Test
    void reviewSummaryReturns404WhenVenueNotFound() throws Exception {
        when(venueRepository.findById(404L)).thenReturn(Optional.empty());

        mvc.perform(get("/venues/404/reviews/summary"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void reviewSummaryReturnsInsufficientDataWithoutCallingAiWhenFewerThanThreeReviews() throws Exception {
        Venue venue = activeVenue(1L, 2L, "Sân Cầu Giấy");
        when(venueRepository.findById(1L)).thenReturn(Optional.of(venue));
        when(reviewRepository.countByVenueId(1L)).thenReturn(2L);
        when(reviewRepository.findLastReviewAtByVenueId(1L)).thenReturn(LocalDateTime.of(2026, 12, 8, 9, 0));

        mvc.perform(get("/venues/1/reviews/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.venueId").value(1))
                .andExpect(jsonPath("$.status").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.cached").value(false))
                .andExpect(jsonPath("$.stale").value(false))
                .andExpect(jsonPath("$.reviewCount").value(2))
                .andExpect(jsonPath("$.minRequiredReviews").value(3))
                .andExpect(jsonPath("$.summaryText").value(nullValue()));

        verify(aiProviderClient, never()).summarizeReviews(any(), anyList());
    }

    @Test
    void reviewSummaryCacheMissCallsAiAndPersistsCache() throws Exception {
        Venue venue = activeVenue(1L, 2L, "Sân Mỹ Đình");
        LocalDateTime lastReviewAt = LocalDateTime.of(2026, 12, 8, 9, 30);
        when(venueRepository.findById(1L)).thenReturn(Optional.of(venue));
        when(reviewRepository.countByVenueId(1L)).thenReturn(4L);
        when(reviewRepository.findLastReviewAtByVenueId(1L)).thenReturn(lastReviewAt);
        when(summaryRepository.findById(1L)).thenReturn(Optional.empty());
        when(reviewRepository.findTop30ByVenueIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(sampleReview(5, "Sân đẹp")));
        when(aiProviderClient.summarizeReviews(eq("Sân Mỹ Đình"), anyList()))
                .thenReturn(new ReviewSummaryAiResult(
                        "Sân Mỹ Đình có chất lượng tốt.",
                        List.of("Mặt sân êm"),
                        List.of("Đông giờ cao điểm"),
                        "POSITIVE",
                        4
                ));
        when(summaryRepository.save(any(VenueReviewSummary.class))).thenAnswer(inv -> inv.getArgument(0));

        mvc.perform(get("/venues/1/reviews/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.cached").value(false))
                .andExpect(jsonPath("$.stale").value(false))
                .andExpect(jsonPath("$.reviewCount").value(4))
                .andExpect(jsonPath("$.summaryText").value("Sân Mỹ Đình có chất lượng tốt."))
                .andExpect(jsonPath("$.pros[0]").value("Mặt sân êm"))
                .andExpect(jsonPath("$.sentiment").value("POSITIVE"));

        verify(aiProviderClient, times(1)).summarizeReviews(eq("Sân Mỹ Đình"), anyList());
        verify(summaryRepository, times(1)).save(any(VenueReviewSummary.class));
    }

    @Test
    void reviewSummaryCacheHitReturnsFromDbWithoutCallingAi() throws Exception {
        Venue venue = activeVenue(1L, 2L, "Sân Mỹ Đình");
        LocalDateTime lastReviewAt = LocalDateTime.of(2026, 12, 8, 9, 30);
        VenueReviewSummary cached = cachedSummary(1L, 4, lastReviewAt, "Tóm tắt đã cache");

        when(venueRepository.findById(1L)).thenReturn(Optional.of(venue));
        when(reviewRepository.countByVenueId(1L)).thenReturn(4L);
        when(reviewRepository.findLastReviewAtByVenueId(1L)).thenReturn(lastReviewAt);
        when(summaryRepository.findById(1L)).thenReturn(Optional.of(cached));

        mvc.perform(get("/venues/1/reviews/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.cached").value(true))
                .andExpect(jsonPath("$.stale").value(false))
                .andExpect(jsonPath("$.summaryText").value("Tóm tắt đã cache"));

        verify(aiProviderClient, never()).summarizeReviews(any(), anyList());
    }

    @Test
    void reviewSummarySnapshotMismatchRefreshesCacheWithAi() throws Exception {
        Venue venue = activeVenue(1L, 2L, "Sân Mỹ Đình");
        LocalDateTime oldLastReviewAt = LocalDateTime.of(2026, 12, 7, 10, 0);
        LocalDateTime newLastReviewAt = LocalDateTime.of(2026, 12, 8, 11, 0);
        VenueReviewSummary oldCache = cachedSummary(1L, 3, oldLastReviewAt, "Bản cũ");

        when(venueRepository.findById(1L)).thenReturn(Optional.of(venue));
        when(reviewRepository.countByVenueId(1L)).thenReturn(5L);
        when(reviewRepository.findLastReviewAtByVenueId(1L)).thenReturn(newLastReviewAt);
        when(summaryRepository.findById(1L)).thenReturn(Optional.of(oldCache));
        when(reviewRepository.findTop30ByVenueIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(sampleReview(5, "Mới cập nhật")));
        when(aiProviderClient.summarizeReviews(eq("Sân Mỹ Đình"), anyList()))
                .thenReturn(new ReviewSummaryAiResult("Bản mới nhất", List.of("Rất tốt"), List.of(), "POSITIVE", 5));
        when(summaryRepository.save(any(VenueReviewSummary.class))).thenAnswer(inv -> inv.getArgument(0));

        mvc.perform(get("/venues/1/reviews/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cached").value(false))
                .andExpect(jsonPath("$.stale").value(false))
                .andExpect(jsonPath("$.reviewCount").value(5))
                .andExpect(jsonPath("$.summaryText").value("Bản mới nhất"));

        verify(aiProviderClient, times(1)).summarizeReviews(eq("Sân Mỹ Đình"), anyList());
        verify(summaryRepository, times(1)).save(any(VenueReviewSummary.class));
    }

    @Test
    void reviewSummaryGracefulDegradationServesStaleCacheOrThrows503() throws Exception {
        Venue venue = activeVenue(1L, 2L, "Sân Mỹ Đình");
        LocalDateTime oldTime = LocalDateTime.of(2026, 12, 7, 10, 0);
        LocalDateTime newTime = LocalDateTime.of(2026, 12, 8, 12, 0);
        VenueReviewSummary oldCache = cachedSummary(1L, 3, oldTime, "Bản cache cũ dự phòng");

        when(venueRepository.findById(1L)).thenReturn(Optional.of(venue));
        when(reviewRepository.countByVenueId(1L)).thenReturn(4L);
        when(reviewRepository.findLastReviewAtByVenueId(1L)).thenReturn(newTime);
        when(reviewRepository.findTop30ByVenueIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(sampleReview(4, "Ổn")));
        when(aiProviderClient.summarizeReviews(eq("Sân Mỹ Đình"), anyList()))
                .thenThrow(AiServiceException.serviceUnavailable("AI_PROVIDER_UNAVAILABLE", "Quota exceeded"));

        // Case 1: Has stale cache -> 200 with stale=true
        when(summaryRepository.findById(1L)).thenReturn(Optional.of(oldCache));
        mvc.perform(get("/venues/1/reviews/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.cached").value(true))
                .andExpect(jsonPath("$.stale").value(true))
                .andExpect(jsonPath("$.summaryText").value("Bản cache cũ dự phòng"));

        // Case 2: No cache -> 503 Problem Details
        when(summaryRepository.findById(1L)).thenReturn(Optional.empty());
        mvc.perform(get("/venues/1/reviews/summary"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("AI_PROVIDER_UNAVAILABLE"));
    }

    // ==================== 3. DAMAGE ASSESSMENT ====================

    @Test
    void damageAssessmentEnforcesAuth401Customer403AndNonOwner404() throws Exception {
        // Unauthenticated -> 401
        mvc.perform(post("/equipment-rentals/10/damage-assessment"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        // CUSTOMER -> 403
        mvc.perform(post("/equipment-rentals/10/damage-assessment")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer customer"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        // Other OWNER who does not own the venue -> 404
        EquipmentRental rental = sampleRental(10L, 2L, "Vợt Yonex");
        when(equipmentRentalRepository.findWithDetailsById(10L)).thenReturn(Optional.of(rental));

        mvc.perform(post("/equipment-rentals/10/damage-assessment")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer other-owner"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void damageAssessmentReturns422WhenAnyOfFourPhotoSlotsMissing() throws Exception {
        EquipmentRental rental = sampleRental(10L, 2L, "Vợt Yonex");
        when(equipmentRentalRepository.findWithDetailsById(10L)).thenReturn(Optional.of(rental));
        when(assessmentRepository.findByRentalId(10L)).thenReturn(Optional.empty());
        when(rentalPhotoRepository.findByRentalId(10L)).thenReturn(List.of(
                samplePhoto(1L, RentalPhotoPhase.CHECK_IN, RentalPhotoAngle.OVERVIEW),
                samplePhoto(2L, RentalPhotoPhase.CHECK_IN, RentalPhotoAngle.DETAIL),
                samplePhoto(3L, RentalPhotoPhase.CHECK_OUT, RentalPhotoAngle.OVERVIEW)
        ));

        mvc.perform(post("/equipment-rentals/10/damage-assessment")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner"))
                .andExpect(status().is(422))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INCOMPLETE_RENTAL_PHOTOS"))
                .andExpect(jsonPath("$.detail").value(containsString("CHECK_OUT_DETAIL")));

        verify(aiProviderClient, never()).assessDamage(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void damageAssessmentPostRunsAiSavesAndSubsequentPostUsesCacheUnlessForceTrue() throws Exception {
        EquipmentRental rental = sampleRental(10L, 2L, "Vợt Yonex");
        when(equipmentRentalRepository.findWithDetailsById(10L)).thenReturn(Optional.of(rental));
        when(rentalPhotoRepository.findByRentalId(10L)).thenReturn(List.of(
                samplePhoto(1L, RentalPhotoPhase.CHECK_IN, RentalPhotoAngle.OVERVIEW),
                samplePhoto(2L, RentalPhotoPhase.CHECK_IN, RentalPhotoAngle.DETAIL),
                samplePhoto(3L, RentalPhotoPhase.CHECK_OUT, RentalPhotoAngle.OVERVIEW),
                samplePhoto(4L, RentalPhotoPhase.CHECK_OUT, RentalPhotoAngle.DETAIL)
        ));
        when(photoDownloader.download(any(RentalPhoto.class)))
                .thenReturn(new RentalPhotoDownloader.DownloadedPhoto(new byte[] {1, 2, 3}, "image/jpeg"));

        // First POST: no existing assessment -> runs AI & saves
        when(assessmentRepository.findByRentalId(10L)).thenReturn(Optional.empty());
        when(aiProviderClient.assessDamage(eq("Vợt Yonex"), any(), eq("image/jpeg"),
                any(), eq("image/jpeg"), any(), eq("image/jpeg"), any(), eq("image/jpeg")))
                .thenReturn(new DamageAssessmentAiResult(
                        "MINOR_WEAR",
                        18,
                        new BigDecimal("0.88"),
                        List.of(new DamageAssessmentAiResult.FindingItem("Viền vợt", "LOW", "Xước nhẹ sơn")),
                        "Trầy xước nhẹ do sử dụng bình thường, không cần khấu trừ cọc."
                ));
        when(assessmentRepository.save(any(RentalDamageAssessment.class))).thenAnswer(inv -> {
            RentalDamageAssessment entity = inv.getArgument(0);
            if (entity.getId() == null) {
                entity.setId(50L);
            }
            return entity;
        });

        mvc.perform(post("/equipment-rentals/10/damage-assessment")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(50))
                .andExpect(jsonPath("$.rentalId").value(10))
                .andExpect(jsonPath("$.conditionStatus").value("MINOR_WEAR"))
                .andExpect(jsonPath("$.damageScore").value(18))
                .andExpect(jsonPath("$.confidence").value(0.88))
                .andExpect(jsonPath("$.findings[0].area").value("Viền vợt"))
                .andExpect(jsonPath("$.modelName").value("stub"))
                .andExpect(jsonPath("$.cached").value(false));

        verify(photoDownloader, times(4)).download(any(RentalPhoto.class));
        verify(aiProviderClient, times(1)).assessDamage(any(), any(), any(), any(), any(), any(), any(), any(), any());

        // Second POST (force=false): returns cached record without calling AI again
        RentalDamageAssessment savedEntity = existingAssessment(50L, 10L, "MINOR_WEAR", 18);
        when(assessmentRepository.findByRentalId(10L)).thenReturn(Optional.of(savedEntity));

        mvc.perform(post("/equipment-rentals/10/damage-assessment")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(50))
                .andExpect(jsonPath("$.cached").value(true))
                .andExpect(jsonPath("$.damageScore").value(18));

        verify(aiProviderClient, times(1)).assessDamage(any(), any(), any(), any(), any(), any(), any(), any(), any());

        // Third POST (force=true): re-runs AI and updates existing record
        when(aiProviderClient.assessDamage(eq("Vợt Yonex"), any(), eq("image/jpeg"),
                any(), eq("image/jpeg"), any(), eq("image/jpeg"), any(), eq("image/jpeg")))
                .thenReturn(new DamageAssessmentAiResult(
                        "DAMAGED",
                        65,
                        new BigDecimal("0.94"),
                        List.of(new DamageAssessmentAiResult.FindingItem("Khung vợt", "HIGH", "Nứt khung rõ rệt")),
                        "Khung vợt bị nứt, đề xuất khấu trừ tiền cọc."
                ));

        mvc.perform(post("/equipment-rentals/10/damage-assessment")
                        .param("force", "true")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(50))
                .andExpect(jsonPath("$.conditionStatus").value("DAMAGED"))
                .andExpect(jsonPath("$.damageScore").value(65))
                .andExpect(jsonPath("$.cached").value(false));

        verify(aiProviderClient, times(2)).assessDamage(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void damageAssessmentGetReturnsSavedRecordOr404WhenNotAssessed() throws Exception {
        EquipmentRental rental = sampleRental(10L, 2L, "Vợt Yonex");
        when(equipmentRentalRepository.findWithDetailsById(10L)).thenReturn(Optional.of(rental));

        // Not assessed yet -> 404 DAMAGE_ASSESSMENT_NOT_FOUND
        when(assessmentRepository.findByRentalId(10L)).thenReturn(Optional.empty());
        mvc.perform(get("/equipment-rentals/10/damage-assessment")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("DAMAGE_ASSESSMENT_NOT_FOUND"));

        // Assessed -> 200
        when(assessmentRepository.findByRentalId(10L))
                .thenReturn(Optional.of(existingAssessment(50L, 10L, "INTACT", 5)));
        mvc.perform(get("/equipment-rentals/10/damage-assessment")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer owner"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(50))
                .andExpect(jsonPath("$.rentalId").value(10))
                .andExpect(jsonPath("$.conditionStatus").value("INTACT"))
                .andExpect(jsonPath("$.damageScore").value(5))
                .andExpect(jsonPath("$.cached").value(true));
    }

    // ==================== HELPERS ====================

    private static Venue activeVenue(Long id, Long ownerId, String name) {
        User owner = new User();
        owner.setId(ownerId);
        Venue venue = new Venue();
        venue.setId(id);
        venue.setName(name);
        venue.setOwner(owner);
        venue.setStatus(VenueStatus.ACTIVE);
        return venue;
    }

    private static Review sampleReview(int rating, String comment) {
        Review review = new Review();
        review.setRating(rating);
        review.setComment(comment);
        review.setCreatedAt(LocalDateTime.of(2026, 12, 8, 9, 0));
        return review;
    }

    private static VenueReviewSummary cachedSummary(Long venueId, int count, LocalDateTime lastReviewAt, String text) {
        VenueReviewSummary summary = new VenueReviewSummary();
        summary.setVenueId(venueId);
        summary.setSummaryText(text);
        summary.setProsJson("[\"Sân sạch\"]");
        summary.setConsJson("[\"Đông tối\"]");
        summary.setSentiment("POSITIVE");
        summary.setReviewCountSnapshot(count);
        summary.setLastReviewAt(lastReviewAt);
        summary.setUpdatedAt(LocalDateTime.of(2026, 12, 8, 9, 45));
        return summary;
    }

    private static EquipmentRental sampleRental(Long rentalId, Long ownerId, String itemName) {
        Venue venue = activeVenue(1L, ownerId, "Sân Cầu Giấy");
        EquipmentAsset asset = new EquipmentAsset();
        asset.setId(100L);
        asset.setVenue(venue);
        asset.setCode("RACKET-01");

        AddonOrder order = new AddonOrder();
        order.setId(200L);
        order.setItemName(itemName);

        EquipmentRental rental = new EquipmentRental();
        rental.setId(rentalId);
        rental.setAsset(asset);
        rental.setAddonOrder(order);
        return rental;
    }

    private static RentalPhoto samplePhoto(Long id, RentalPhotoPhase phase, RentalPhotoAngle angle) {
        RentalPhoto photo = new RentalPhoto();
        photo.setId(id);
        photo.setPhase(phase);
        photo.setAngle(angle);
        photo.setContentType("image/jpeg");
        photo.setCloudinaryPublicId("pub-" + id);
        return photo;
    }

    private static RentalDamageAssessment existingAssessment(Long id, Long rentalId, String status, int score) {
        RentalDamageAssessment entity = new RentalDamageAssessment();
        entity.setId(id);
        entity.setRentalId(rentalId);
        entity.setConditionStatus(status);
        entity.setDamageScore(score);
        entity.setConfidence(new BigDecimal("0.91"));
        entity.setFindingsJson("[{\"area\":\"Khung\",\"severity\":\"LOW\",\"description\":\"Bình thường\"}]");
        entity.setRecommendation("Đủ điều kiện hoàn cọc.");
        entity.setModelName("stub");
        entity.setCreatedAt(LocalDateTime.of(2026, 12, 8, 9, 50));
        return entity;
    }
}
