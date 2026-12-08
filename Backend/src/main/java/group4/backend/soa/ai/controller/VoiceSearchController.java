package group4.backend.soa.ai.controller;

import group4.backend.soa.ai.dto.VoiceSearchResponse;
import group4.backend.soa.ai.service.VoiceSearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/ai")
@RequiredArgsConstructor
public class VoiceSearchController {
    private final VoiceSearchService voiceSearchService;

    @PostMapping(value = "/voice-search", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<VoiceSearchResponse> voiceSearch(@RequestPart("audio") MultipartFile audio) {
        return ResponseEntity.ok(voiceSearchService.searchByVoice(audio));
    }
}
