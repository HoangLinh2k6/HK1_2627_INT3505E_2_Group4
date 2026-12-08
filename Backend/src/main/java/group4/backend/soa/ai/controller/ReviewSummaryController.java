package group4.backend.soa.ai.controller;

import group4.backend.soa.ai.dto.ReviewSummaryResponse;
import group4.backend.soa.ai.service.ReviewSummaryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/venues/{venueId}/reviews")
@RequiredArgsConstructor
public class ReviewSummaryController {
    private final ReviewSummaryService reviewSummaryService;

    @GetMapping("/summary")
    public ResponseEntity<ReviewSummaryResponse> getVenueReviewSummary(@PathVariable Long venueId) {
        return ResponseEntity.ok(reviewSummaryService.getVenueReviewSummary(venueId));
    }
}
