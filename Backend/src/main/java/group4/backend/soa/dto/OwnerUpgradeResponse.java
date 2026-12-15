package group4.backend.soa.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import group4.backend.soa.entity.OwnerUpgradeRequest;
import group4.backend.soa.enums.OwnerRequestStatus;
import java.time.LocalDateTime;

public record OwnerUpgradeResponse(
        Long id,
        Long userId,
        String userEmail,
        String userFullName,
        String userRole,
        String applicantFullName,
        String applicantEmail,
        String applicantPhone,
        String businessName,
        String phone,
        String note,
        String businessLicenseNumber,
        String sportsLicenseNumber,
        String bankName,
        String bankAccountHolder,
        boolean kycComplete,
        String idCardNumberMasked,
        String bankAccountNumberMasked,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String idCardNumber,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String bankAccountNumber,
        OwnerRequestStatus status,
        Long reviewedBy,
        String reviewNote,
        LocalDateTime createdAt,
        LocalDateTime reviewedAt
) {
    public static OwnerUpgradeResponse from(OwnerUpgradeRequest request) {
        return forApplicant(request);
    }

    public static OwnerUpgradeResponse forApplicant(OwnerUpgradeRequest request) {
        return build(request, false);
    }

    public static OwnerUpgradeResponse forAdmin(OwnerUpgradeRequest request) {
        return build(request, true);
    }

    private static OwnerUpgradeResponse build(OwnerUpgradeRequest request, boolean includeSensitivePii) {
        var u = request.getUser();
        boolean kycComplete = isPresent(request.getIdCardNumber())
                && isPresent(request.getBusinessLicenseNumber())
                && isPresent(request.getBankName())
                && isPresent(request.getBankAccountNumber())
                && isPresent(request.getBankAccountHolder());
        return new OwnerUpgradeResponse(
                request.getId(),
                u != null ? u.getId() : null,
                u != null ? u.getEmail() : null,
                u != null ? u.getFullName() : null,
                u != null && u.getRole() != null ? u.getRole().name() : null,
                u != null ? u.getFullName() : null,
                u != null ? u.getEmail() : null,
                u != null ? u.getPhone() : null,
                request.getBusinessName(),
                request.getPhone(),
                request.getNote(),
                request.getBusinessLicenseNumber(),
                request.getSportsLicenseNumber(),
                request.getBankName(),
                request.getBankAccountHolder(),
                kycComplete,
                maskTrailingFour(request.getIdCardNumber()),
                maskTrailingFour(request.getBankAccountNumber()),
                includeSensitivePii ? request.getIdCardNumber() : null,
                includeSensitivePii ? request.getBankAccountNumber() : null,
                request.getStatus(),
                request.getReviewedBy(),
                request.getReviewNote(),
                request.getCreatedAt(),
                request.getReviewedAt()
        );
    }

    public static String maskTrailingFour(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.strip();
        if (trimmed.length() <= 4) {
            return "*".repeat(trimmed.length());
        }
        return "*".repeat(trimmed.length() - 4) + trimmed.substring(trimmed.length() - 4);
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }
}
