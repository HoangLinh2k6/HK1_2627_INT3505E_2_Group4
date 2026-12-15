package group4.backend.soa.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.rate-limit")
public class RateLimitProperties {
    private boolean enabled = true;
    private int authPerMinute = 5;
    private int aiPerMinute = 10;
    private int defaultPerMinute = 120;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getAuthPerMinute() {
        return authPerMinute;
    }

    public void setAuthPerMinute(int authPerMinute) {
        this.authPerMinute = authPerMinute;
    }

    public int getAiPerMinute() {
        return aiPerMinute;
    }

    public void setAiPerMinute(int aiPerMinute) {
        this.aiPerMinute = aiPerMinute;
    }

    public int getDefaultPerMinute() {
        return defaultPerMinute;
    }

    public void setDefaultPerMinute(int defaultPerMinute) {
        this.defaultPerMinute = defaultPerMinute;
    }
}
