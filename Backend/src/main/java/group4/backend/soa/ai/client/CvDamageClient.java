package group4.backend.soa.ai.client;

import group4.backend.soa.ai.config.AiProperties;
import group4.backend.soa.ai.dto.DamageAssessmentAiResult;
import group4.backend.soa.error.AiServiceException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

public class CvDamageClient {
    public static final String DEFAULT_MODEL_NAME = "cv-u2net-siamese-v1";
    private static final String API_KEY_HEADER = "X-Internal-Api-Key";
    private static final String ASSESS_PATH = "/internal/v1/damage-assess";
    private static final Logger log = LoggerFactory.getLogger(CvDamageClient.class);

    private final AiProperties.Cv cvProperties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public CvDamageClient(AiProperties.Cv cvProperties, ObjectMapper objectMapper) {
        this(cvProperties, createRestClient(cvProperties.getTimeoutSeconds()), objectMapper);
    }

    public CvDamageClient(AiProperties.Cv cvProperties, RestClient restClient, ObjectMapper objectMapper) {
        this.cvProperties = cvProperties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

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
        String endpoint = buildEndpoint(cvProperties.getBaseUrl());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("equipmentName", (equipmentName == null || equipmentName.isBlank()) ? "Dụng cụ thể thao" : equipmentName.trim());
        body.put("checkInOverview", imagePayload(checkInOverview, checkInOverviewMime));
        body.put("checkOutOverview", imagePayload(checkOutOverview, checkOutOverviewMime));
        body.put("checkInDetail", imagePayload(checkInDetail, checkInDetailMime));
        body.put("checkOutDetail", imagePayload(checkOutDetail, checkOutDetailMime));

        long startNanos = System.nanoTime();
        try {
            RestClient.RequestBodySpec req = restClient.post()
                    .uri(endpoint)
                    .contentType(MediaType.APPLICATION_JSON);

            String apiKey = cvProperties.getApiKey();
            if (apiKey != null && !apiKey.isBlank()) {
                req = req.header(API_KEY_HEADER, apiKey.trim());
            }

            String rawJson = req.body(body).retrieve().body(String.class);
            long latencyMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
            if (rawJson == null || rawJson.isBlank()) {
                throw AiServiceException.unprocessableEntity("CV_EMPTY_RESPONSE", "CV service returned an empty response.");
            }
            DamageAssessmentAiResult parsed = objectMapper.readValue(rawJson, DamageAssessmentAiResult.class);
            String modelName = (parsed.modelName() == null || parsed.modelName().isBlank())
                    ? DEFAULT_MODEL_NAME
                    : parsed.modelName().trim();
            log.info("CV damage assessment succeeded: model={}, score={}, confidence={}, latencyMs={}",
                    modelName, parsed.damageScore(), parsed.confidence(), latencyMs);
            return new DamageAssessmentAiResult(
                    parsed.conditionStatus(),
                    parsed.damageScore(),
                    parsed.confidence(),
                    parsed.findings(),
                    parsed.recommendation(),
                    modelName
            );
        } catch (JacksonException ex) {
            throw AiServiceException.unprocessableEntity(
                    "CV_INVALID_RESPONSE",
                    "CV service returned malformed JSON for DamageAssessmentAiResult."
            );
        } catch (RestClientResponseException ex) {
            throw AiServiceException.serviceUnavailable(
                    "CV_SERVICE_ERROR",
                    "CV service returned HTTP status " + ex.getStatusCode().value() + "."
            );
        } catch (ResourceAccessException ex) {
            throw AiServiceException.serviceUnavailable(
                    "CV_SERVICE_TIMEOUT",
                    "CV service could not be reached within the configured timeout."
            );
        } catch (RestClientException ex) {
            throw AiServiceException.serviceUnavailable(
                    "CV_SERVICE_UNAVAILABLE",
                    "CV service request failed unexpectedly."
            );
        }
    }

    private static Map<String, Object> imagePayload(byte[] bytes, String mimeType) {
        byte[] safeBytes = bytes != null ? bytes : new byte[0];
        String resolvedMime = (mimeType == null || mimeType.isBlank()) ? "image/jpeg" : mimeType.trim();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("dataBase64", Base64.getEncoder().encodeToString(safeBytes));
        payload.put("mimeType", resolvedMime);
        return payload;
    }

    private static String buildEndpoint(String baseUrl) {
        String normalized = (baseUrl == null || baseUrl.isBlank()) ? "http://127.0.0.1:8001" : baseUrl.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized + ASSESS_PATH;
    }

    private static RestClient createRestClient(int timeoutSeconds) {
        int safeTimeout = Math.max(1, timeoutSeconds);
        Duration timeout = Duration.ofSeconds(safeTimeout);
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(timeout)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(timeout);
        return RestClient.builder().requestFactory(requestFactory).build();
    }
}
