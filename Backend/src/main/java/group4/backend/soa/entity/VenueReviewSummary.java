package group4.backend.soa.entity;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "venue_review_summaries")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
@Getter
@Setter
@NoArgsConstructor
public class VenueReviewSummary {
    @Id
    @Column(name = "venue_id")
    private Long venueId;

    @Column(name = "summary_text", columnDefinition = "TEXT", nullable = false)
    private String summaryText;

    @Column(name = "pros_json", columnDefinition = "TEXT", nullable = false)
    private String prosJson;

    @Column(name = "cons_json", columnDefinition = "TEXT", nullable = false)
    private String consJson;

    @Column(name = "sentiment", length = 32, nullable = false)
    private String sentiment = "NEUTRAL";

    @Column(name = "review_count_snapshot", nullable = false)
    private int reviewCountSnapshot;

    @Column(name = "last_review_at")
    private LocalDateTime lastReviewAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
