package group4.backend.soa.ai.client;

import group4.backend.soa.ai.config.AiProperties;
import group4.backend.soa.ai.dto.DamageAssessmentAiResult;
import group4.backend.soa.ai.dto.ReviewSummaryAiResult;
import group4.backend.soa.ai.dto.VoiceSearchAiResult;
import group4.backend.soa.error.AiServiceException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

public class GeminiAiProviderClient implements AiProviderClient {
    private static final Logger log = LoggerFactory.getLogger(GeminiAiProviderClient.class);
    private static final String API_KEY_HEADER = "x-goog-api-key";

    private final AiProperties properties;
    private final ApiKeyRotator keyRotator;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public GeminiAiProviderClient(AiProperties properties, ApiKeyRotator keyRotator, ObjectMapper objectMapper) {
        this(properties, keyRotator, createRestClient(properties.getGemini().getTimeoutSeconds()), objectMapper);
    }

    public GeminiAiProviderClient(
            AiProperties properties,
            ApiKeyRotator keyRotator,
            RestClient restClient,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.keyRotator = keyRotator;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public VoiceSearchAiResult extractSearchFilters(
            byte[] audioBytes,
            String mimeType,
            List<Map<String, Object>> activeSportsCatalog
    ) {
        ZoneId vnZone = ZoneId.of("Asia/Ho_Chi_Minh");
        LocalDate today = LocalDate.now(vnZone);
        String catalogJson = toJson(activeSportsCatalog != null ? activeSportsCatalog : List.of());
        String prompt = """
                You are an AI assistant for a Vietnamese sports court booking app.
                Transcribe the attached Vietnamese audio and extract court search filters.
                Current date in Asia/Ho_Chi_Minh: %s (%s).
                Resolve relative Vietnamese date expressions like "hôm nay", "tối nay", "ngày mai", "cuối tuần này" into exact ISO date (YYYY-MM-DD) for targetDate.
                Active sports catalog: %s
                Return ONLY a valid JSON object matching this exact schema:
                {
                  "transcript": "string",
                  "district": "string or null",
                  "sportId": 1,
                  "sportCode": "string or null",
                  "targetDate": "YYYY-MM-DD or null",
                  "startTime": "HH:mm or null",
                  "maxPricePerHour": 200000,
                  "warnings": ["string"]
                }
                """.formatted(today, today.getDayOfWeek(), catalogJson);

        List<Map<String, Object>> parts = new ArrayList<>();
        parts.add(textPart(prompt));
        if (audioBytes != null && audioBytes.length > 0) {
            String resolvedMime = (mimeType == null || mimeType.isBlank()) ? "audio/webm" : mimeType;
            parts.add(inlineDataPart(resolvedMime, audioBytes));
        }

        String rawJson = generateJsonContent("voice-search", parts);
        return parseDto(rawJson, VoiceSearchAiResult.class);
    }

    @Override
    public ReviewSummaryAiResult summarizeReviews(String venueName, List<Map<String, Object>> reviews) {
        String reviewsJson = toJson(reviews != null ? reviews : List.of());
        String prompt = """
                You are an AI assistant for a Vietnamese sports court booking app.
                Summarize customer reviews in Vietnamese for venue "%s".
                Reviews JSON: %s
                Return ONLY a valid JSON object matching this exact schema:
                {
                  "summaryText": "string in Vietnamese",
                  "pros": ["string in Vietnamese"],
                  "cons": ["string in Vietnamese"],
                  "sentiment": "POSITIVE | NEUTRAL | NEGATIVE | MIXED",
                  "analyzedCount": 0
                }
                """.formatted(venueName != null ? venueName : "", reviewsJson);

        String rawJson = generateJsonContent("review-summary", List.of(textPart(prompt)));
        return parseDto(rawJson, ReviewSummaryAiResult.class);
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
        String prompt = """
                You are an AI inspection assistant for sports equipment rentals.
                Compare the check-in (before) photos and check-out (after) photos for equipment "%s".
                Respond in Vietnamese for findings descriptions and recommendation.
                Return ONLY a valid JSON object matching this exact schema:
                {
                  "conditionStatus": "INTACT | MINOR_WEAR | DAMAGED | SEVERE_DAMAGE",
                  "damageScore": 0,
                  "confidence": 0.90,
                  "findings": [
                    {
                      "area": "string",
                      "severity": "LOW | MEDIUM | HIGH",
                      "description": "string in Vietnamese"
                    }
                  ],
                  "recommendation": "string in Vietnamese"
                }
                """.formatted(equipmentName != null ? equipmentName : "");

        List<Map<String, Object>> parts = new ArrayList<>();
        parts.add(textPart(prompt));
        appendImagePart(parts, "Check-in overview photo:", checkInOverview, checkInOverviewMime);
        appendImagePart(parts, "Check-out overview photo:", checkOutOverview, checkOutOverviewMime);
        appendImagePart(parts, "Check-in detail photo:", checkInDetail, checkInDetailMime);
        appendImagePart(parts, "Check-out detail photo:", checkOutDetail, checkOutDetailMime);

        String rawJson = generateJsonContent("damage-assessment", parts);
        return parseDto(rawJson, DamageAssessmentAiResult.class);
    }

    private String generateJsonContent(String operation, List<Map<String, Object>> parts) {
        if (keyRotator.isEmpty()) {
            // Delegates to ApiKeyRotator to throw standardized HTTP 503 AiServiceException
            keyRotator.nextKey();
        }

        AiProperties.Gemini gemini = properties.getGemini();
        int maxRetries = Math.max(1, gemini.getMaxRetries());
        int maxAttempts = Math.min(maxRetries, keyRotator.size());
        String endpoint = buildEndpoint(gemini.getBaseUrl(), gemini.getModel());
        Map<String, Object> requestBody = buildRequestBody(parts);

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            ApiKeyRotator.KeySlot slot = keyRotator.nextKey();
            long startNanos = System.nanoTime();
            try {
                JsonNode response = restClient.post()
                        .uri(endpoint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(API_KEY_HEADER, slot.apiKey())
                        .body(requestBody)
                        .retrieve()
                        .body(JsonNode.class);

                long latencyMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
                log.info("Gemini AI call succeeded: operation={}, model={}, key={}, latencyMs={}",
                        operation, gemini.getModel(), slot.label(), latencyMs);
                return extractCandidateText(response);
            } catch (RestClientResponseException ex) {
                long latencyMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
                HttpStatusCode status = ex.getStatusCode();
                boolean retryable = status.value() == 429 || status.is5xxServerError();
                log.warn("Gemini AI call failed: operation={}, model={}, key={}, status={}, latencyMs={}, attempt={}/{}",
                        operation, gemini.getModel(), slot.label(), status.value(), latencyMs, attempt, maxAttempts);

                if (retryable && attempt < maxAttempts) {
                    continue;
                }
                if (retryable) {
                    throw AiServiceException.serviceUnavailable(
                            "AI_PROVIDER_UNAVAILABLE",
                            "AI provider is temporarily unavailable after exhausting " + attempt + " attempt(s)."
                    );
                }
                throw AiServiceException.unprocessableEntity(
                        "AI_REQUEST_REJECTED",
                        "AI provider rejected the request with HTTP status " + status.value() + "."
                );
            } catch (ResourceAccessException ex) {
                long latencyMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
                log.warn("Gemini AI call network/timeout error: operation={}, model={}, key={}, latencyMs={}, attempt={}/{}",
                        operation, gemini.getModel(), slot.label(), latencyMs, attempt, maxAttempts);
                if (attempt < maxAttempts) {
                    continue;
                }
                throw AiServiceException.serviceUnavailable(
                        "AI_PROVIDER_UNAVAILABLE",
                        "AI provider could not be reached within the configured timeout."
                );
            } catch (RestClientException ex) {
                long latencyMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
                log.warn("Gemini AI call client error: operation={}, model={}, key={}, latencyMs={}",
                        operation, gemini.getModel(), slot.label(), latencyMs);
                throw AiServiceException.serviceUnavailable(
                        "AI_PROVIDER_UNAVAILABLE",
                        "AI provider request failed unexpectedly."
                );
            }
        }

        throw AiServiceException.serviceUnavailable(
                "AI_PROVIDER_UNAVAILABLE",
                "AI provider is temporarily unavailable."
        );
    }

    private String extractCandidateText(JsonNode response) {
        if (response == null) {
            throw AiServiceException.unprocessableEntity("AI_EMPTY_RESPONSE", "AI provider returned an empty response.");
        }
        JsonNode textNode = response.path("candidates").path(0).path("content").path("parts").path(0).path("text");
        if (textNode.isMissingNode() || textNode.isNull()) {
            throw AiServiceException.unprocessableEntity("AI_EMPTY_RESPONSE", "AI provider response did not contain output text.");
        }
        String text = textNode.asString();
        if (text == null || text.isBlank()) {
            throw AiServiceException.unprocessableEntity("AI_EMPTY_RESPONSE", "AI provider response text was blank.");
        }
        return text.trim();
    }

    private <T> T parseDto(String rawJson, Class<T> targetType) {
        try {
            return objectMapper.readValue(rawJson, targetType);
        } catch (JacksonException ex) {
            throw AiServiceException.unprocessableEntity(
                    "AI_INVALID_RESPONSE",
                    "AI provider returned malformed JSON for " + targetType.getSimpleName() + "."
            );
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JacksonException ex) {
            throw AiServiceException.unprocessableEntity("AI_SERIALIZATION_ERROR", "Failed to serialize AI prompt payload.");
        }
    }

    private static Map<String, Object> buildRequestBody(List<Map<String, Object>> parts) {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("parts", parts);

        Map<String, Object> generationConfig = new LinkedHashMap<>();
        generationConfig.put("responseMimeType", "application/json");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("contents", List.of(content));
        body.put("generationConfig", generationConfig);
        return body;
    }

    private static void appendImagePart(List<Map<String, Object>> parts, String label, byte[] imageBytes, String mimeType) {
        if (imageBytes == null || imageBytes.length == 0) {
            return;
        }
        String resolvedMime = (mimeType == null || mimeType.isBlank()) ? "image/jpeg" : mimeType;
        parts.add(textPart(label));
        parts.add(inlineDataPart(resolvedMime, imageBytes));
    }

    private static Map<String, Object> textPart(String text) {
        return Map.of("text", text);
    }

    private static Map<String, Object> inlineDataPart(String mimeType, byte[] data) {
        Map<String, Object> inlineData = new LinkedHashMap<>();
        inlineData.put("mimeType", mimeType);
        inlineData.put("data", Base64.getEncoder().encodeToString(data));
        return Map.of("inlineData", inlineData);
    }

    private static String buildEndpoint(String baseUrl, String model) {
        String normalizedBase = (baseUrl == null || baseUrl.isBlank())
                ? "https://generativelanguage.googleapis.com/v1beta"
                : baseUrl.trim();
        while (normalizedBase.endsWith("/")) {
            normalizedBase = normalizedBase.substring(0, normalizedBase.length() - 1);
        }
        String normalizedModel = (model == null || model.isBlank()) ? "gemini-3.5-flash-lite" : model.trim();
        return normalizedBase + "/models/" + normalizedModel + ":generateContent";
    }

    private static RestClient createRestClient(int timeoutSeconds) {
        int safeTimeout = Math.max(1, timeoutSeconds);
        Duration timeout = Duration.ofSeconds(safeTimeout);
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(timeout);
        return RestClient.builder().requestFactory(requestFactory).build();
    }
}
