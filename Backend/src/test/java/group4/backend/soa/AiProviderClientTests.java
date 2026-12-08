package group4.backend.soa;

import group4.backend.soa.ai.client.AiProviderClient;
import group4.backend.soa.ai.client.ApiKeyRotator;
import group4.backend.soa.ai.client.GeminiAiProviderClient;
import group4.backend.soa.ai.client.StubAiProviderClient;
import group4.backend.soa.ai.config.AiClientConfiguration;
import group4.backend.soa.ai.config.AiProperties;
import group4.backend.soa.ai.dto.DamageAssessmentAiResult;
import group4.backend.soa.ai.dto.ReviewSummaryAiResult;
import group4.backend.soa.ai.dto.VoiceSearchAiResult;
import group4.backend.soa.error.AiServiceException;
import group4.backend.soa.error.ApiErrorResponse;
import group4.backend.soa.error.GlobalExceptionHandler;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class AiProviderClientTests {
    private static final String BASE_URL = "https://generativelanguage.googleapis.com/v1beta";
    private static final String MODEL = "gemini-3.5-flash-lite";
    private static final String ENDPOINT = BASE_URL + "/models/" + MODEL + ":generateContent";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void apiKeyRotatorCyclesThroughSixKeysInOrderAndHidesRawKeyInToString() {
        List<String> keys = List.of("key-1", "key-2", "key-3", "key-4", "key-5", "key-6");
        ApiKeyRotator rotator = new ApiKeyRotator(keys);

        assertThat(rotator.size()).isEqualTo(6);
        for (int i = 0; i < 6; i++) {
            ApiKeyRotator.KeySlot slot = rotator.nextKey();
            assertThat(slot.apiKey()).isEqualTo("key-" + (i + 1));
            assertThat(slot.slotNumber()).isEqualTo(i + 1);
            assertThat(slot.totalSlots()).isEqualTo(6);
            assertThat(slot.toString()).isEqualTo("slot " + (i + 1) + "/6").doesNotContain("key-");
        }
        // Wraps back to key-1 on the 7th call
        ApiKeyRotator.KeySlot wrapped = rotator.nextKey();
        assertThat(wrapped.apiKey()).isEqualTo("key-1");
        assertThat(wrapped.slotNumber()).isEqualTo(1);
    }

    @Test
    void apiKeyRotatorThrows503WhenNoKeysConfigured() {
        ApiKeyRotator rotator = new ApiKeyRotator(List.of("  ", ""));

        assertThat(rotator.isEmpty()).isTrue();
        assertThatThrownBy(rotator::nextKey)
                .isInstanceOfSatisfying(AiServiceException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(ex.getCode()).isEqualTo("AI_API_KEY_NOT_CONFIGURED");
                });
    }

    @Test
    void aiPropertiesParsesCommaSeparatedKeysWithTrimAndBlankRemoval() {
        AiProperties properties = new AiProperties();
        properties.getGemini().setApiKeys("  k1 , k2, , k3 ,  ");

        assertThat(properties.getGemini().parsedApiKeys()).containsExactly("k1", "k2", "k3");
    }

    @Test
    void stubAiProviderClientReturnsCompleteVietnameseDtosForAllThreeMethods() {
        StubAiProviderClient stub = new StubAiProviderClient();

        VoiceSearchAiResult voice = stub.extractSearchFilters(
                new byte[] {1, 2, 3},
                "audio/webm",
                List.of(Map.of("id", 2L, "code", "PICKLEBALL", "name", "Pickleball"))
        );
        assertThat(voice).isNotNull();
        assertThat(voice.transcript()).isNotBlank();
        assertThat(voice.district()).isNotBlank();
        assertThat(voice.sportId()).isEqualTo(2L);
        assertThat(voice.sportCode()).isEqualTo("PICKLEBALL");
        assertThat(voice.targetDate()).isNotNull();
        assertThat(voice.startTime()).isNotNull();
        assertThat(voice.maxPricePerHour()).isPositive();
        assertThat(voice.warnings()).isNotNull();

        ReviewSummaryAiResult summary = stub.summarizeReviews(
                "Sân Cầu Giấy Arena",
                List.of(Map.of("rating", 5, "comment", "Sân rất đẹp"), Map.of("rating", 4, "comment", "Đèn sáng"))
        );
        assertThat(summary).isNotNull();
        assertThat(summary.summaryText()).contains("Sân Cầu Giấy Arena");
        assertThat(summary.pros()).isNotEmpty();
        assertThat(summary.cons()).isNotEmpty();
        assertThat(summary.sentiment()).isNotBlank();
        assertThat(summary.analyzedCount()).isEqualTo(2);

        DamageAssessmentAiResult damage = stub.assessDamage(
                "Vợt cầu lông Yonex",
                new byte[] {1}, "image/jpeg",
                new byte[] {2}, "image/jpeg",
                new byte[] {3}, "image/jpeg",
                new byte[] {4}, "image/jpeg"
        );
        assertThat(damage).isNotNull();
        assertThat(damage.conditionStatus()).isEqualTo("INTACT");
        assertThat(damage.damageScore()).isBetween(0, 100);
        assertThat(damage.confidence()).isBetween(BigDecimal.ZERO, BigDecimal.ONE);
        assertThat(damage.findings()).isNotEmpty();
        assertThat(damage.recommendation()).isNotBlank();
    }

    @Test
    void geminiClientParsesJsonResponseAndSendsHeaderAndBase64InlineData() throws Exception {
        AiProperties properties = liveProperties("secret-key-1,secret-key-2", 6);
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GeminiAiProviderClient client = new GeminiAiProviderClient(
                properties,
                new ApiKeyRotator(properties.getGemini().parsedApiKeys()),
                builder.build(),
                objectMapper
        );

        byte[] audio = new byte[] {10, 20, 30, 40};
        String expectedBase64 = Base64.getEncoder().encodeToString(audio);
        String aiJson = """
                {
                  "transcript": "Đặt sân cầu lông quận Thanh Xuân tối mai 18 giờ",
                  "district": "Thanh Xuân",
                  "sportId": 3,
                  "sportCode": "BADMINTON",
                  "targetDate": "2026-12-09",
                  "startTime": "18:00",
                  "maxPricePerHour": 180000,
                  "warnings": []
                }
                """;

        server.expect(requestTo(ENDPOINT))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-goog-api-key", "secret-key-1"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(request -> {
                    String body = ((MockClientHttpRequest) request).getBodyAsString();
                    assertThat(body)
                            .contains("\"responseMimeType\":\"application/json\"")
                            .contains("\"mimeType\":\"audio/webm\"")
                            .contains("\"data\":\"" + expectedBase64 + "\"");
                    assertThat(request.getURI().getQuery()).isNull();
                })
                .andRespond(withSuccess(geminiEnvelope(aiJson), MediaType.APPLICATION_JSON));

        VoiceSearchAiResult result = client.extractSearchFilters(
                audio,
                "audio/webm",
                List.of(Map.of("id", 3L, "code", "BADMINTON", "name", "Cầu lông"))
        );

        assertThat(result.transcript()).contains("Thanh Xuân");
        assertThat(result.district()).isEqualTo("Thanh Xuân");
        assertThat(result.sportId()).isEqualTo(3L);
        assertThat(result.sportCode()).isEqualTo("BADMINTON");
        assertThat(result.targetDate()).isEqualTo(LocalDate.of(2026, 12, 9));
        assertThat(result.startTime()).isEqualTo(LocalTime.of(18, 0));
        assertThat(result.maxPricePerHour()).isEqualTo(180_000L);
        server.verify();
    }

    @Test
    void geminiClientRotatesToNextKeyOn429AndSucceeds() throws Exception {
        AiProperties properties = liveProperties("secret-key-1,secret-key-2", 6);
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GeminiAiProviderClient client = new GeminiAiProviderClient(
                properties,
                new ApiKeyRotator(properties.getGemini().parsedApiKeys()),
                builder.build(),
                objectMapper
        );

        String aiJson = """
                {
                  "summaryText": "Sân đẹp, thoáng mát và dễ đặt lịch.",
                  "pros": ["Mặt sân tốt", "Đèn sáng"],
                  "cons": ["Đông cuối tuần"],
                  "sentiment": "POSITIVE",
                  "analyzedCount": 1
                }
                """;

        server.expect(requestTo(ENDPOINT))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-goog-api-key", "secret-key-1"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"code\":429,\"message\":\"Quota exceeded\"}}"));

        server.expect(requestTo(ENDPOINT))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-goog-api-key", "secret-key-2"))
                .andRespond(withSuccess(geminiEnvelope(aiJson), MediaType.APPLICATION_JSON));

        ReviewSummaryAiResult result = client.summarizeReviews(
                "Sân Mỹ Đình",
                List.of(Map.of("rating", 5, "comment", "Rất hài lòng"))
        );

        assertThat(result.summaryText()).isEqualTo("Sân đẹp, thoáng mát và dễ đặt lịch.");
        assertThat(result.sentiment()).isEqualTo("POSITIVE");
        assertThat(result.analyzedCount()).isEqualTo(1);
        server.verify();
    }

    @Test
    void geminiClientThrows503WithoutLeakingRawApiKeysWhenAllKeysReturn429() {
        AiProperties properties = liveProperties("super-secret-key-alpha,super-secret-key-beta", 6);
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GeminiAiProviderClient client = new GeminiAiProviderClient(
                properties,
                new ApiKeyRotator(properties.getGemini().parsedApiKeys()),
                builder.build(),
                objectMapper
        );

        server.expect(requestTo(ENDPOINT))
                .andExpect(header("x-goog-api-key", "super-secret-key-alpha"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body("rate limited"));

        server.expect(requestTo(ENDPOINT))
                .andExpect(header("x-goog-api-key", "super-secret-key-beta"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body("rate limited"));

        assertThatThrownBy(() -> client.assessDamage(
                "Vợt Pickleball",
                new byte[] {1}, "image/jpeg",
                new byte[] {2}, "image/jpeg",
                new byte[] {3}, "image/jpeg",
                new byte[] {4}, "image/jpeg"
        )).isInstanceOfSatisfying(AiServiceException.class, ex -> {
            assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
            assertThat(ex.getCode()).isEqualTo("AI_PROVIDER_UNAVAILABLE");
            assertThat(ex.getMessage())
                    .doesNotContain("super-secret-key-alpha")
                    .doesNotContain("super-secret-key-beta");
            assertThat(ex.getReason())
                    .doesNotContain("super-secret-key-alpha")
                    .doesNotContain("super-secret-key-beta");
        });
        server.verify();
    }

    @Test
    void aiClientConfigurationSelectsStubByDefaultAndGeminiWhenLive() {
        AiClientConfiguration config = new AiClientConfiguration();

        AiProperties stubProps = new AiProperties();
        AiProviderClient defaultClient = config.aiProviderClient(
                stubProps, config.apiKeyRotator(stubProps), objectMapper);
        assertThat(defaultClient).isInstanceOf(StubAiProviderClient.class);

        AiProperties liveProps = liveProperties("key-1,key-2", 6);
        AiProviderClient liveClient = config.aiProviderClient(
                liveProps, config.apiKeyRotator(liveProps), objectMapper);
        assertThat(liveClient).isInstanceOf(GeminiAiProviderClient.class);
    }

    @Test
    void globalExceptionHandlerMapsAiServiceExceptionToRfc9457ProblemDetails() {
        StaticListableBeanFactory beanFactory = new StaticListableBeanFactory();
        Instant fixedNow = Instant.parse("2026-12-08T07:00:00Z");
        beanFactory.addBean("clock", Clock.fixed(fixedNow, ZoneOffset.UTC));
        GlobalExceptionHandler handler = new GlobalExceptionHandler(beanFactory.getBeanProvider(Clock.class));

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/ai/voice-search");
        AiServiceException ex503 = AiServiceException.serviceUnavailable(
                "AI_PROVIDER_UNAVAILABLE", "AI provider is temporarily unavailable.");

        ResponseEntity<ApiErrorResponse> response = handler.handleAiServiceException(ex503, request);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().type()).isEqualTo("urn:keosan:problem:ai-provider-unavailable");
        assertThat(response.getBody().status()).isEqualTo(503);
        assertThat(response.getBody().code()).isEqualTo("AI_PROVIDER_UNAVAILABLE");
        assertThat(response.getBody().instance()).isEqualTo("/api/v1/ai/voice-search");
        assertThat(response.getBody().timestamp()).isEqualTo(fixedNow);

        AiServiceException ex422 = AiServiceException.unprocessableEntity(
                "AI_INVALID_RESPONSE", "AI provider returned malformed JSON.");
        ResponseEntity<ApiErrorResponse> response422 = handler.handleAiServiceException(ex422, request);
        assertThat(response422.getStatusCode().value()).isEqualTo(422);
        assertThat(response422.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response422.getBody()).isNotNull();
        assertThat(response422.getBody().type()).isEqualTo("urn:keosan:problem:ai-invalid-response");
        assertThat(response422.getBody().code()).isEqualTo("AI_INVALID_RESPONSE");
    }

    private AiProperties liveProperties(String keysCsv, int maxRetries) {
        AiProperties properties = new AiProperties();
        properties.setProvider("live");
        properties.getGemini().setBaseUrl(BASE_URL);
        properties.getGemini().setModel(MODEL);
        properties.getGemini().setApiKeys(keysCsv);
        properties.getGemini().setTimeoutSeconds(10);
        properties.getGemini().setMaxRetries(maxRetries);
        return properties;
    }

    private String geminiEnvelope(String innerJson) throws Exception {
        Map<String, Object> envelope = Map.of(
                "candidates", List.of(
                        Map.of("content", Map.of("parts", List.of(Map.of("text", innerJson))))
                )
        );
        return objectMapper.writeValueAsString(envelope);
    }
}
