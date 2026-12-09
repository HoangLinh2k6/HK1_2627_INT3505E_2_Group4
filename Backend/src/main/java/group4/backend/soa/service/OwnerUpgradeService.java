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
        req.setNote(note == null || note.isBlank() ? null : note.strip());
        req.setStatus(OwnerRequestStatus.PENDING);
        req.setCreatedAt(LocalDateTime.now(clock.withZone(VN_ZONE)));
        return OwnerUpgradeResponse.from(requests.save(req));
    }

    @Transactional(readOnly = true)
    public List<OwnerUpgradeResponse> listMine(Long userId) {
        return requests.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(OwnerUpgradeResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<OwnerUpgradeResponse> listForAdmin(OwnerRequestStatus status) {
        List<OwnerUpgradeRequest> found = status == null
                ? requests.findAllByOrderByCreatedAtDesc()
                : requests.findByStatusOrderByCreatedAtDesc(status);
        return found.stream().map(OwnerUpgradeResponse::from).toList();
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
        req.setReviewNote(reviewNote == null || reviewNote.isBlank() ? null : reviewNote.strip());
        req.setReviewedAt(LocalDateTime.now(clock.withZone(VN_ZONE)));
        return OwnerUpgradeResponse.from(requests.save(req));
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
        req.setReviewNote(reviewNote == null || reviewNote.isBlank() ? null : reviewNote.strip());
        req.setReviewedAt(LocalDateTime.now(clock.withZone(VN_ZONE)));
        return OwnerUpgradeResponse.from(requests.save(req));
    }
}
