package group4.backend.soa.controller;

import group4.backend.soa.ai.config.AiProperties;
import java.util.Locale;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {
    private final ObjectProvider<AiProperties> aiPropertiesProvider;

    public HealthController(ObjectProvider<AiProperties> aiPropertiesProvider) {
        this.aiPropertiesProvider = aiPropertiesProvider;
    }

    @GetMapping("/health")
    public ResponseEntity<HealthStatus> health() {
        AiProperties properties = aiPropertiesProvider.getIfAvailable();
        String rawProvider = properties != null ? properties.getProvider() : "stub";
        String provider = "live".equalsIgnoreCase(rawProvider) ? "live" : "stub";
        return ResponseEntity.ok(new HealthStatus("UP", provider.toLowerCase(Locale.ROOT)));
    }

    public record HealthStatus(String status, String aiProvider) {
    }
}
