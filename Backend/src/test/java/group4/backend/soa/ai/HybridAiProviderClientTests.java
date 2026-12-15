package group4.backend.soa.ai;

import group4.backend.soa.ai.client.AiProviderClient;
import group4.backend.soa.ai.client.CvDamageClient;
import group4.backend.soa.ai.client.HybridAiProviderClient;
import group4.backend.soa.ai.config.AiClientConfiguration;
import group4.backend.soa.ai.config.AiProperties;
import group4.backend.soa.ai.dto.DamageAssessmentAiResult;
import group4.backend.soa.ai.dto.ReviewSummaryAiResult;
import group4.backend.soa.ai.dto.VoiceSearchAiResult;
import group4.backend.soa.error.AiServiceException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class HybridAiProviderClientTests {
    private static final BigDecimal THRESHOLD = new BigDecimal("0.75");
    private static final byte[] IMG = new byte[] {1, 2, 3, 4};

    @Test
    void returnsCvResultWithoutCallingFallbackWhenConfidenceMeetsThreshold() {
        CvDamageClient cvClient = mock(CvDamageClient.class);
        AiProviderClient fallback = mock(AiProviderClient.class);

        DamageAssessmentAiResult cvResult = new DamageAssessmentAiResult(
                "INTACT",
                7,
                new BigDecimal("0.88"),
                List.of(new DamageAssessmentAiResult.FindingItem("Tổng quan thiết bị", "LOW", "Không có hư hại mới.")),
                "Thiết bị nguyên vẹn.",
                CvDamageClient.DEFAULT_MODEL_NAME
        );
        when(cvClient.assessDamage(
                anyString(), any(), anyString(), any(), anyString(), any(), anyString(), any(), anyString()
        )).thenReturn(cvResult);

        HybridAiProviderClient hybrid = new HybridAiProviderClient(cvClient, fallback, THRESHOLD);
        DamageAssessmentAiResult result = hybrid.assessDamage(
                "Vợt cầu lông",
                IMG, "image/jpeg",
                IMG, "image/jpeg",
                IMG, "image/jpeg",
                IMG, "image/jpeg"
        );

        assertThat(result.conditionStatus()).isEqualTo("INTACT");
        assertThat(result.damageScore()).isEqualTo(7);
        assertThat(result.confidence()).isEqualByComparingTo("0.88");
        assertThat(result.modelName()).isEqualTo("cv-u2net-siamese-v1");
        verify(fallback, never()).assessDamage(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void fallsBackAutomaticallyWhenCvConfidenceIsBelowThreshold() {
        CvDamageClient cvClient = mock(CvDamageClient.class);
        AiProviderClient fallback = mock(AiProviderClient.class);

        DamageAssessmentAiResult lowConfCv = new DamageAssessmentAiResult(
                "MINOR_WEAR",
                32,
                new BigDecimal("0.62"),
                List.of(),
                "Ảnh hơi mờ.",
                CvDamageClient.DEFAULT_MODEL_NAME
        );
        DamageAssessmentAiResult fallbackResult = new DamageAssessmentAiResult(
                "DAMAGED",
                64,
                new BigDecimal("0.91"),
                List.of(new DamageAssessmentAiResult.FindingItem("Khung vợt", "HIGH", "Phát hiện vết nứt.")),
                "Cần đối chiếu bồi thường."
        );

        when(cvClient.assessDamage(
                anyString(), any(), anyString(), any(), anyString(), any(), anyString(), any(), anyString()
        )).thenReturn(lowConfCv);
        when(fallback.assessDamage(
                anyString(), any(), anyString(), any(), anyString(), any(), anyString(), any(), anyString()
        )).thenReturn(fallbackResult);

        HybridAiProviderClient hybrid = new HybridAiProviderClient(cvClient, fallback, THRESHOLD);
        DamageAssessmentAiResult result = hybrid.assessDamage(
                "Vợt cầu lông",
                IMG, "image/jpeg",
                IMG, "image/jpeg",
                IMG, "image/jpeg",
                IMG, "image/jpeg"
        );

        assertThat(result).isSameAs(fallbackResult);
        verify(fallback).assessDamage(
                "Vợt cầu lông",
                IMG, "image/jpeg",
                IMG, "image/jpeg",
                IMG, "image/jpeg",
                IMG, "image/jpeg"
        );
    }

    @Test
    void fallsBackWithoutCrashingWhenCvServiceTimesOutOrErrors() {
        CvDamageClient cvClient = mock(CvDamageClient.class);
        AiProviderClient fallback = mock(AiProviderClient.class);

        DamageAssessmentAiResult fallbackResult = new DamageAssessmentAiResult(
                "INTACT",
                5,
                new BigDecimal("0.90"),
                List.of(),
                "Nguyên vẹn."
        );
        when(cvClient.assessDamage(
                anyString(), any(), anyString(), any(), anyString(), any(), anyString(), any(), anyString()
        )).thenThrow(AiServiceException.serviceUnavailable("CV_SERVICE_TIMEOUT", "Timeout"));
        when(fallback.assessDamage(
                anyString(), any(), anyString(), any(), anyString(), any(), anyString(), any(), anyString()
        )).thenReturn(fallbackResult);

        HybridAiProviderClient hybrid = new HybridAiProviderClient(cvClient, fallback, THRESHOLD);
        DamageAssessmentAiResult result = hybrid.assessDamage(
                "Bóng đá",
                IMG, "image/jpeg",
                IMG, "image/jpeg",
                IMG, "image/jpeg",
                IMG, "image/jpeg"
        );

        assertThat(result).isSameAs(fallbackResult);
        verify(fallback).assessDamage(
                "Bóng đá",
                IMG, "image/jpeg",
                IMG, "image/jpeg",
                IMG, "image/jpeg",
                IMG, "image/jpeg"
        );
    }

    @Test
    void delegatesVoiceSearchAndReviewSummaryToFallbackProvider() {
        CvDamageClient cvClient = mock(CvDamageClient.class);
        AiProviderClient fallback = mock(AiProviderClient.class);

        VoiceSearchAiResult voiceExpected = new VoiceSearchAiResult(
                "Tìm sân cầu lông",
                "Cầu Giấy",
                1L,
                "BADMINTON",
                LocalDate.of(2026, 12, 15),
                LocalTime.of(19, 0),
                200_000L,
                List.of()
        );
        ReviewSummaryAiResult summaryExpected = new ReviewSummaryAiResult(
                "Sân đẹp",
                List.of("Ánh sáng tốt"),
                List.of("Đông tối cuối tuần"),
                "POSITIVE",
                3
        );
        when(fallback.extractSearchFilters(any(), anyString(), anyList())).thenReturn(voiceExpected);
        when(fallback.summarizeReviews(anyString(), anyList())).thenReturn(summaryExpected);

        HybridAiProviderClient hybrid = new HybridAiProviderClient(cvClient, fallback, THRESHOLD);

        VoiceSearchAiResult voiceActual = hybrid.extractSearchFilters(new byte[] {9}, "audio/webm", List.of());
        ReviewSummaryAiResult summaryActual = hybrid.summarizeReviews("Sân A", List.of(Map.of("rating", 5)));

        assertThat(voiceActual).isSameAs(voiceExpected);
        assertThat(summaryActual).isSameAs(summaryExpected);
        verify(fallback).extractSearchFilters(any(), anyString(), anyList());
        verify(fallback).summarizeReviews("Sân A", List.of(Map.of("rating", 5)));
    }

    @Test
    void cvDamageClientSendsInternalApiKeyAndParsesResponse() {
        AiProperties.Cv cvProps = new AiProperties.Cv();
        cvProps.setBaseUrl("http://127.0.0.1:8001");
        cvProps.setApiKey("internal-secret");

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        ObjectMapper mapper = new ObjectMapper();
        CvDamageClient client = new CvDamageClient(cvProps, builder.build(), mapper);

        String responseJson = """
                {
                  "modelName": "cv-u2net-siamese-v1",
                  "conditionStatus": "INTACT",
                  "damageScore": 6,
                  "confidence": 0.91,
                  "findings": [
                    {
                      "area": "Tổng quan thiết bị",
                      "severity": "LOW",
                      "description": "Không phát hiện hư hại."
                    }
                  ],
                  "recommendation": "Đủ điều kiện hoàn cọc."
                }
                """;

        server.expect(requestTo("http://127.0.0.1:8001/internal/v1/damage-assess"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Internal-Api-Key", "internal-secret"))
                .andRespond(withSuccess(responseJson, MediaType.APPLICATION_JSON));

        DamageAssessmentAiResult result = client.assessDamage(
                "Vợt Pickleball",
                IMG, "image/png",
                IMG, "image/png",
                IMG, "image/png",
                IMG, "image/png"
        );

        assertThat(result.modelName()).isEqualTo("cv-u2net-siamese-v1");
        assertThat(result.conditionStatus()).isEqualTo("INTACT");
        assertThat(result.damageScore()).isEqualTo(6);
        assertThat(result.confidence()).isEqualByComparingTo("0.91");
        server.verify();
    }

    @Test
    void aiClientConfigurationWiresHybridProviderWhenConfigured() {
        AiClientConfiguration config = new AiClientConfiguration();
        AiProperties props = new AiProperties();
        props.setProvider("hybrid");
        props.getCv().setFallbackProvider("stub");

        AiProviderClient client = config.aiProviderClient(props, config.apiKeyRotator(props), new ObjectMapper());
        assertThat(client).isInstanceOf(HybridAiProviderClient.class);
    }
}
