package group4.backend.soa.ai.config;

import group4.backend.soa.ai.client.AiProviderClient;
import group4.backend.soa.ai.client.ApiKeyRotator;
import group4.backend.soa.ai.client.GeminiAiProviderClient;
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
        if ("live".equalsIgnoreCase(properties.getProvider())) {
            return new GeminiAiProviderClient(properties, apiKeyRotator, objectMapper);
        }
        return new StubAiProviderClient();
    }
}
