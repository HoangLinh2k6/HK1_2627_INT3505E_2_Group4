package group4.backend.soa.service;

import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.entity.Review;
import group4.backend.soa.enums.BookingStatus;
import group4.backend.soa.error.Validators;
import group4.backend.soa.repository.ReviewRepository;
import group4.backend.soa.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ReviewService {

    private final ReviewRepository reviewRepository;
    private final VenueRepository venueRepository;

    public Page<Review> getReviewsByVenueId(Long venueId, Pageable pageable) {
        Validators.validatePagination(pageable.getPageNumber(), pageable.getPageSize());
        if (!venueRepository.existsById(venueId)) {
            throw AccessRules.notFound("Venue", venueId);
        }
        return reviewRepository.findVerifiedByVenue(venueId, BookingStatus.COMPLETED, pageable);
    }

    public Review getReviewById(Long id) {
        return reviewRepository.findById(id)
                .orElseThrow(() -> AccessRules.notFound("Review", id));
    }

    public Review createReview(Review review) {
        return reviewRepository.save(review);
    }

    public void updateReview(Long reviewId, Review review) {
        Review existingReview = reviewRepository.findById(reviewId)
                .orElseThrow(() -> AccessRules.notFound("Review", reviewId));
        if (review.getRating() != null) {
            existingReview.setRating(review.getRating());
        }
        if (review.getComment() != null) {
            existingReview.setComment(review.getComment().strip());
        }
        reviewRepository.save(existingReview);
    }

    public void deleteReview(Long reviewId) {
        Review review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> AccessRules.notFound("Review", reviewId));
        reviewRepository.delete(review);
    }
}
