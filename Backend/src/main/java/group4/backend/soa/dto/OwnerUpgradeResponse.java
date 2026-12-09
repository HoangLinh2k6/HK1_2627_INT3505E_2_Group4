package group4.backend.soa.dto;

import group4.backend.soa.entity.OwnerUpgradeRequest;
import group4.backend.soa.enums.OwnerRequestStatus;
import java.time.LocalDateTime;

public record OwnerUpgradeResponse(
        Long id,
        Long userId,
        String userEmail,
        String userFullName,
        String userRole,
        String businessName,
        String phone,
        String note,
        OwnerRequestStatus status,
        Long reviewedBy,
        String reviewNote,
        LocalDateTime createdAt,
        LocalDateTime reviewedAt
) {
    public static OwnerUpgradeResponse from(OwnerUpgradeRequest request) {
        var u = request.getUser();
        return new OwnerUpgradeResponse(
                request.getId(),
                u != null ? u.getId() : null,
                u != null ? u.getEmail() : null,
                u != null ? u.getFullName() : null,
                u != null && u.getRole() != null ? u.getRole().name() : null,
                request.getBusinessName(),
                request.getPhone(),
                request.getNote(),
                request.getStatus(),
                request.getReviewedBy(),
                request.getReviewNote(),
                request.getCreatedAt(),
                request.getReviewedAt()
        );
    }
}
