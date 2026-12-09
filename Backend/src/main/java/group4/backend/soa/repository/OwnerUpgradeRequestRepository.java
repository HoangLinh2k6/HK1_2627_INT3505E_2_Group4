package group4.backend.soa.repository;

import group4.backend.soa.entity.OwnerUpgradeRequest;
import group4.backend.soa.enums.OwnerRequestStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OwnerUpgradeRequestRepository extends JpaRepository<OwnerUpgradeRequest, Long> {
    @EntityGraph(attributePaths = {"user"})
    List<OwnerUpgradeRequest> findByUserIdOrderByCreatedAtDesc(Long userId);

    boolean existsByUserIdAndStatus(Long userId, OwnerRequestStatus status);

    @EntityGraph(attributePaths = {"user"})
    List<OwnerUpgradeRequest> findAllByOrderByCreatedAtDesc();

    @EntityGraph(attributePaths = {"user"})
    List<OwnerUpgradeRequest> findByStatusOrderByCreatedAtDesc(OwnerRequestStatus status);

    @EntityGraph(attributePaths = {"user"})
    Optional<OwnerUpgradeRequest> findWithUserById(Long id);
}
