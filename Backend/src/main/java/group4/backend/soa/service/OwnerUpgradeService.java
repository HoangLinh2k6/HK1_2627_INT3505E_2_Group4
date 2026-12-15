package group4.backend.soa.service;

import group4.backend.soa.dto.OwnerUpgradeResponse;
import group4.backend.soa.entity.OwnerUpgradeRequest;
import group4.backend.soa.entity.User;
import group4.backend.soa.enums.OwnerRequestStatus;
import group4.backend.soa.enums.Role;
import group4.backend.soa.error.ApiException;
import group4.backend.soa.repository.OwnerUpgradeRequestRepository;
import group4.backend.soa.repository.UserRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OwnerUpgradeService {
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final OwnerUpgradeRequestRepository requests;
    private final UserRepository users;
    private final Clock clock;

    @Transactional
    public OwnerUpgradeResponse submit(Long userId, String businessName, String phone, String note) {
        return submit(userId, businessName, phone, note, null, null, null, null, null, null);
    }

    @Transactional
    public OwnerUpgradeResponse submit(
            Long userId,
            String businessName,
            String phone,
            String note,
            String idCardNumber,
            String businessLicenseNumber,
            String sportsLicenseNumber,
            String bankName,
            String bankAccountNumber,
            String bankAccountHolder) {
        User user = users.findById(userId)
                .orElseThrow(() -> ApiException.notFound("USER_NOT_FOUND", "User not found."));
        if (user.getRole() != Role.CUSTOMER) {
            throw ApiException.conflict("ALREADY_PRIVILEGED_ROLE",
                    "Only CUSTOMER accounts can submit an owner upgrade request.");
        }
        if (requests.existsByUserIdAndStatus(userId, OwnerRequestStatus.PENDING)) {
            throw ApiException.conflict("OWNER_REQUEST_ALREADY_PENDING",
                    "You already have a pending owner upgrade request waiting for admin approval.");
        }
        OwnerUpgradeRequest req = new OwnerUpgradeRequest();
        req.setUser(user);
        req.setBusinessName(businessName.strip());
        req.setPhone(phone.strip());
        req.setNote(cleanOptional(note));
        req.setIdCardNumber(cleanOptional(idCardNumber));
        req.setBusinessLicenseNumber(cleanOptional(businessLicenseNumber));
        req.setSportsLicenseNumber(cleanOptional(sportsLicenseNumber));
        req.setBankName(cleanOptional(bankName));
        req.setBankAccountNumber(cleanOptional(bankAccountNumber));
        req.setBankAccountHolder(cleanOptional(bankAccountHolder));
        req.setStatus(OwnerRequestStatus.PENDING);
        req.setCreatedAt(LocalDateTime.now(clock.withZone(VN_ZONE)));
        return OwnerUpgradeResponse.forApplicant(requests.save(req));
    }

    @Transactional(readOnly = true)
    public List<OwnerUpgradeResponse> listMine(Long userId) {
        return requests.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(OwnerUpgradeResponse::forApplicant)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<OwnerUpgradeResponse> listForAdmin(OwnerRequestStatus status) {
        List<OwnerUpgradeRequest> found = status == null
                ? requests.findAllByOrderByCreatedAtDesc()
                : requests.findByStatusOrderByCreatedAtDesc(status);
        return found.stream().map(OwnerUpgradeResponse::forAdmin).toList();
    }

    @Transactional
    public OwnerUpgradeResponse approve(Long requestId, Long adminId, String reviewNote) {
        OwnerUpgradeRequest req = requests.findWithUserById(requestId)
                .orElseThrow(() -> ApiException.notFound("OWNER_REQUEST_NOT_FOUND", "Owner upgrade request not found."));
        if (req.getStatus() != OwnerRequestStatus.PENDING) {
            throw ApiException.conflict("OWNER_REQUEST_NOT_PENDING",
                    "Only PENDING owner upgrade requests can be approved.");
        }
        User user = req.getUser();
        if (user.getRole() == Role.CUSTOMER) {
            user.setRole(Role.OWNER);
            users.save(user);
        }
        req.setStatus(OwnerRequestStatus.APPROVED);
        req.setReviewedBy(adminId);
        req.setReviewNote(cleanOptional(reviewNote));
        req.setReviewedAt(LocalDateTime.now(clock.withZone(VN_ZONE)));
        return OwnerUpgradeResponse.forAdmin(requests.save(req));
    }

    @Transactional
    public OwnerUpgradeResponse reject(Long requestId, Long adminId, String reviewNote) {
        OwnerUpgradeRequest req = requests.findWithUserById(requestId)
                .orElseThrow(() -> ApiException.notFound("OWNER_REQUEST_NOT_FOUND", "Owner upgrade request not found."));
        if (req.getStatus() != OwnerRequestStatus.PENDING) {
            throw ApiException.conflict("OWNER_REQUEST_NOT_PENDING",
                    "Only PENDING owner upgrade requests can be rejected.");
        }
        req.setStatus(OwnerRequestStatus.REJECTED);
        req.setReviewedBy(adminId);
        req.setReviewNote(cleanOptional(reviewNote));
        req.setReviewedAt(LocalDateTime.now(clock.withZone(VN_ZONE)));
        return OwnerUpgradeResponse.forAdmin(requests.save(req));
    }

    private static String cleanOptional(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
