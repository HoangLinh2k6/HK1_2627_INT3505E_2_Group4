package group4.backend.soa.ai.config;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.ai")
public class AiProperties {
    private String provider = "stub";
    private Gemini gemini = new Gemini();
    private Cv cv = new Cv();

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public Gemini getGemini() {
        return gemini;
    }

    public void setGemini(Gemini gemini) {
        this.gemini = gemini != null ? gemini : new Gemini();
    }

    public Cv getCv() {
        return cv;
    }

    public void setCv(Cv cv) {
        this.cv = cv != null ? cv : new Cv();
    }

    public static class Gemini {
        private String model = "gemini-3.5-flash-lite";
        private String baseUrl = "https://generativelanguage.googleapis.com/v1beta";
        private String apiKeys = "";
        private int timeoutSeconds = 20;
        private int maxRetries = 6;

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getApiKeys() {
            return apiKeys;
        }

        public void setApiKeys(String apiKeys) {
            this.apiKeys = apiKeys;
        }

        public int getTimeoutSeconds() {
            return timeoutSeconds;
        }

        public void setTimeoutSeconds(int timeoutSeconds) {
            this.timeoutSeconds = timeoutSeconds;
        }

        public int getMaxRetries() {
            return maxRetries;
        }

        public void setMaxRetries(int maxRetries) {
            this.maxRetries = maxRetries;
        }

        public List<String> parsedApiKeys() {
            if (apiKeys == null || apiKeys.isBlank()) {
                return List.of();
            }
            return Arrays.stream(apiKeys.split(","))
                    .map(String::trim)
                    .filter(key -> !key.isEmpty())
                    .toList();
        }
    }

    public static class Cv {
        private String baseUrl = "http://127.0.0.1:8001";
        private int timeoutSeconds = 5;
        private BigDecimal confidenceThreshold = new BigDecimal("0.75");
        private String apiKey = "";
        private String fallbackProvider = "live";

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public int getTimeoutSeconds() {
            return timeoutSeconds;
        }

        public void setTimeoutSeconds(int timeoutSeconds) {
            this.timeoutSeconds = timeoutSeconds;
        }

        public BigDecimal getConfidenceThreshold() {
            return confidenceThreshold;
        }

        public void setConfidenceThreshold(BigDecimal confidenceThreshold) {
            this.confidenceThreshold = confidenceThreshold != null ? confidenceThreshold : new BigDecimal("0.75");
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getFallbackProvider() {
            return fallbackProvider;
        }

        public void setFallbackProvider(String fallbackProvider) {
            this.fallbackProvider = fallbackProvider;
        }
    }
}
