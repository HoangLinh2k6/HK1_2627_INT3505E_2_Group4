package group4.backend.soa.entity;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonIgnore;
import group4.backend.soa.enums.BookingStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "bookings",
        indexes = {
                @Index(name = "idx_booking_court_time", columnList = "court_id, start_time, end_time"),
                @Index(name = "idx_booking_court_status_time", columnList = "court_id, status, start_time, end_time")
        },
        uniqueConstraints = @UniqueConstraint(name = "uk_booking_user_request", columnNames = {"user_id", "request_key"}))
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
@Getter @Setter @NoArgsConstructor
public class Booking {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "court_id", nullable = false)
    private Court court;

    @Column(name = "start_time", nullable = false)
    private LocalDateTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalDateTime endTime;

    @Column(name = "total_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalPrice;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BookingStatus status;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    private LocalDateTime checkedInAt;

    private LocalDateTime checkedOutAt;

    @Column(length = 500)
    private String note;

    @Column(name = "cancel_reason", length = 300)
    private String cancelReason;

    @JsonIgnore
    @Column(name = "request_key", length = 64, columnDefinition = "varchar(64) character set ascii collate ascii_bin")
    private String requestKey;
}
