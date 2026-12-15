package group4.backend.soa.ai.config;

import group4.backend.soa.ai.client.AiProviderClient;
import group4.backend.soa.ai.client.ApiKeyRotator;
import group4.backend.soa.ai.client.CvDamageClient;
import group4.backend.soa.ai.client.GeminiAiProviderClient;
import group4.backend.soa.ai.client.HybridAiProviderClient;
import group4.backend.soa.ai.client.StubAiProviderClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import tools.jackson.databind.ObjectMapper;

@Configuration
@EnableConfigurationProperties(AiProperties.class)
public class AiClientConfiguration {

    @Bean
    public ApiKeyRotator apiKeyRotator(AiProperties properties) {
        return new ApiKeyRotator(properties.getGemini().parsedApiKeys());
    }

    @Bean
    @Primary
    public AiProviderClient aiProviderClient(
            AiProperties properties,
            ApiKeyRotator apiKeyRotator,
            ObjectMapper objectMapper
    ) {
        String provider = properties.getProvider();
        if ("live".equalsIgnoreCase(provider)) {
            return new GeminiAiProviderClient(properties, apiKeyRotator, objectMapper);
        }
        if ("hybrid".equalsIgnoreCase(provider)) {
            AiProviderClient fallback = "live".equalsIgnoreCase(properties.getCv().getFallbackProvider())
                    ? new GeminiAiProviderClient(properties, apiKeyRotator, objectMapper)
                    : new StubAiProviderClient();
            CvDamageClient cvDamageClient = new CvDamageClient(properties.getCv(), objectMapper);
            return new HybridAiProviderClient(cvDamageClient, fallback, properties.getCv().getConfidenceThreshold());
        }
        return new StubAiProviderClient();
    }
}
