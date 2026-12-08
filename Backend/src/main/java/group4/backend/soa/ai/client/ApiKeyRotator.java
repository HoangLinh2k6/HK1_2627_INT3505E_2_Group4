package group4.backend.soa.ai.client;

import group4.backend.soa.error.AiServiceException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ApiKeyRotator {
    private static final Logger log = LoggerFactory.getLogger(ApiKeyRotator.class);

    private final List<String> apiKeys;
    private final AtomicInteger counter = new AtomicInteger(0);

    public ApiKeyRotator(List<String> apiKeys) {
        if (apiKeys == null) {
            this.apiKeys = List.of();
        } else {
            this.apiKeys = apiKeys.stream()
                    .filter(key -> key != null && !key.isBlank())
                    .map(String::trim)
                    .toList();
        }
    }

    public KeySlot nextKey() {
        if (apiKeys.isEmpty()) {
            throw AiServiceException.serviceUnavailable(
                    "AI_API_KEY_NOT_CONFIGURED",
                    "AI provider is enabled in live mode, but no API keys are configured."
            );
        }
        int index = Math.floorMod(counter.getAndIncrement(), apiKeys.size());
        KeySlot slot = new KeySlot(index + 1, apiKeys.size(), apiKeys.get(index));
        log.debug("Selected AI API key {}", slot.label());
        return slot;
    }

    public int size() {
        return apiKeys.size();
    }

    public boolean isEmpty() {
        return apiKeys.isEmpty();
    }

    public record KeySlot(int slotNumber, int totalSlots, String apiKey) {
        public String label() {
            return "slot " + slotNumber + "/" + totalSlots;
        }

        @Override
        public String toString() {
            return label();
        }
    }
}
