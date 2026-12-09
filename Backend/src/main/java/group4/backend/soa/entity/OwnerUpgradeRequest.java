package group4.backend.soa.entity;

import group4.backend.soa.enums.OwnerRequestStatus;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(
        name = "owner_upgrade_requests",
        indexes = {
                @Index(name = "idx_owner_req_user_status", columnList = "user_id, status"),
                @Index(name = "idx_owner_req_status_created", columnList = "status, created_at")
        }
)
@Getter
@Setter
public class OwnerUpgradeRequest {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "business_name", nullable = false, length = 160)
    private String businessName;

    @Column(name = "phone", nullable = false, length = 20)
    private String phone;

    @Column(name = "note", length = 500)
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private OwnerRequestStatus status;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "review_note", length = 500)
    private String reviewNote;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;
}
