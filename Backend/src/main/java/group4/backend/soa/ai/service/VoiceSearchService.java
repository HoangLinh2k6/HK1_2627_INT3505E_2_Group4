package group4.backend.soa.ai.service;

import group4.backend.soa.ai.client.AiProviderClient;
import group4.backend.soa.ai.dto.VoiceSearchAiResult;
import group4.backend.soa.ai.dto.VoiceSearchResponse;
import group4.backend.soa.entity.SportType;
import group4.backend.soa.error.ApiErrorResponse.FieldError;
import group4.backend.soa.error.ApiException;
import group4.backend.soa.repository.SportTypeRepository;
import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
public class VoiceSearchService {
    public static final long MAX_AUDIO_BYTES = 5L * 1024 * 1024;
    public static final Set<String> ALLOWED_AUDIO_MIME_TYPES = Set.of(
            "audio/webm",
            "audio/wav",
            "audio/x-wav",
            "audio/mpeg",
            "audio/mp3",
            "audio/ogg",
            "audio/mp4",
            "audio/m4a",
            "audio/aac"
    );

    private final SportTypeRepository sportTypeRepository;
    private final AiProviderClient aiProviderClient;

    @Transactional(readOnly = true)
    public VoiceSearchResponse searchByVoice(MultipartFile audio) {
        if (audio == null || audio.isEmpty()) {
            throw ApiException.badRequest(
                    "EMPTY_AUDIO_FILE",
                    "Audio file is required and must not be empty.",
                    FieldError.of("audio", "EMPTY_AUDIO_FILE", "Audio file is required and must not be empty.")
            );
        }
        if (audio.getSize() > MAX_AUDIO_BYTES) {
            String message = "Audio file size (" + audio.getSize() + " bytes) exceeds the maximum allowed 5 MiB (5,242,880 bytes).";
            throw ApiException.badRequest(
                    "AUDIO_FILE_TOO_LARGE",
                    message,
                    FieldError.of("audio", "AUDIO_FILE_TOO_LARGE", message)
            );
        }

        String normalizedMime = normalizeMimeType(audio.getContentType());
        if (normalizedMime == null || !ALLOWED_AUDIO_MIME_TYPES.contains(normalizedMime)) {
            String message = "Unsupported audio MIME type '" + audio.getContentType()
                    + "'. Supported types: audio/webm, audio/wav, audio/x-wav, audio/mpeg, audio/mp3, audio/ogg, audio/mp4, audio/m4a, audio/aac.";
            throw ApiException.badRequest(
                    "UNSUPPORTED_AUDIO_TYPE",
                    message,
                    FieldError.of("audio", "UNSUPPORTED_AUDIO_TYPE", message, audio.getContentType())
            );
        }

        byte[] audioBytes;
        try {
            audioBytes = audio.getBytes();
        } catch (IOException ex) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_AUDIO_DATA",
                    "Failed to read uploaded audio file.",
                    List.of(FieldError.of("audio", "INVALID_AUDIO_DATA", "Audio file could not be read.")),
                    ex
            );
        }
        if (audioBytes.length == 0) {
            throw ApiException.badRequest(
                    "EMPTY_AUDIO_FILE",
                    "Audio file is required and must not be empty.",
                    FieldError.of("audio", "EMPTY_AUDIO_FILE", "Audio file is required and must not be empty.")
            );
        }

        List<SportType> activeSports = sportTypeRepository.findAll();
        Map<Long, SportType> sportsById = new LinkedHashMap<>();
        Map<String, SportType> sportsByCode = new LinkedHashMap<>();
        List<Map<String, Object>> catalog = new ArrayList<>();

        for (SportType sport : activeSports) {
            String code = toSportCode(sport.getName());
            sportsById.put(sport.getId(), sport);
            if (!code.isBlank()) {
                sportsByCode.putIfAbsent(code, sport);
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", sport.getId());
            item.put("code", code);
            item.put("name", sport.getName());
            catalog.add(item);
        }

        VoiceSearchAiResult aiResult = aiProviderClient.extractSearchFilters(audioBytes, normalizedMime, catalog);
        return sanitize(aiResult, sportsById, sportsByCode);
    }

    private VoiceSearchResponse sanitize(
            VoiceSearchAiResult aiResult,
            Map<Long, SportType> sportsById,
            Map<String, SportType> sportsByCode
    ) {
        List<String> warnings = new ArrayList<>();
        if (aiResult != null && aiResult.warnings() != null) {
            aiResult.warnings().stream()
                    .filter(w -> w != null && !w.isBlank())
                    .map(String::trim)
                    .forEach(warnings::add);
        }

        String transcript = aiResult != null && aiResult.transcript() != null ? aiResult.transcript().trim() : "";
        String district = cleanBlank(aiResult != null ? aiResult.district() : null);

        Long resolvedSportId = aiResult != null ? aiResult.sportId() : null;
        String resolvedSportCode = cleanBlank(aiResult != null ? aiResult.sportCode() : null);

        if (resolvedSportId != null) {
            SportType matched = sportsById.get(resolvedSportId);
            if (matched != null) {
                resolvedSportCode = toSportCode(matched.getName());
            } else {
                warnings.add("Unrecognized sportId '" + resolvedSportId + "' was ignored.");
                resolvedSportId = null;
                resolvedSportCode = matchSportByCode(resolvedSportCode, sportsByCode, warnings);
                if (resolvedSportCode != null) {
                    SportType byCode = sportsByCode.get(resolvedSportCode);
                    if (byCode != null) {
                        resolvedSportId = byCode.getId();
                    }
                }
            }
        } else if (resolvedSportCode != null) {
            resolvedSportCode = matchSportByCode(resolvedSportCode, sportsByCode, warnings);
            if (resolvedSportCode != null) {
                SportType byCode = sportsByCode.get(resolvedSportCode);
                if (byCode != null) {
                    resolvedSportId = byCode.getId();
                }
            }
        }

        Long maxPricePerHour = aiResult != null ? aiResult.maxPricePerHour() : null;
        if (maxPricePerHour != null && maxPricePerHour < 0) {
            warnings.add("Negative maxPricePerHour was ignored.");
            maxPricePerHour = null;
        }

        var targetDate = aiResult != null ? aiResult.targetDate() : null;
        var startTime = aiResult != null ? aiResult.startTime() : null;

        String q = buildKeyword(district, resolvedSportId != null ? sportsById.get(resolvedSportId).getName() : null);

        VoiceSearchResponse.Filters filters = new VoiceSearchResponse.Filters(
                q,
                district,
                resolvedSportId,
                resolvedSportId,
                resolvedSportCode,
                targetDate,
                targetDate,
                startTime,
                startTime,
                maxPricePerHour,
                maxPricePerHour
        );

        return new VoiceSearchResponse(transcript, filters, List.copyOf(warnings));
    }

    private static String matchSportByCode(
            String rawCode,
            Map<String, SportType> sportsByCode,
            List<String> warnings
    ) {
        if (rawCode == null) {
            return null;
        }
        String normalizedCode = toSportCode(rawCode);
        if (sportsByCode.containsKey(normalizedCode)) {
            return normalizedCode;
        }
        warnings.add("Unrecognized sportCode '" + rawCode + "' was ignored.");
        return null;
    }

    static String normalizeMimeType(String rawContentType) {
        if (rawContentType == null || rawContentType.isBlank()) {
            return null;
        }
        int semicolon = rawContentType.indexOf(';');
        String base = semicolon >= 0 ? rawContentType.substring(0, semicolon) : rawContentType;
        String trimmed = base.trim().toLowerCase(Locale.ROOT);
        return trimmed.isEmpty() ? null : trimmed;
    }

    static String toSportCode(String name) {
        if (name == null || name.isBlank()) {
            return "";
        }
        String normalized = Normalizer.normalize(name.trim(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replace('đ', 'd')
                .replace('Đ', 'D')
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        return normalized;
    }

    private static String cleanBlank(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static String buildKeyword(String district, String sportName) {
        if (district != null && sportName != null) {
            return sportName + " " + district;
        }
        if (sportName != null) {
            return sportName;
        }
        return district;
    }
}
