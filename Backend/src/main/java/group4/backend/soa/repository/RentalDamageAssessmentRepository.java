package group4.backend.soa.repository;

import group4.backend.soa.entity.RentalDamageAssessment;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RentalDamageAssessmentRepository extends JpaRepository<RentalDamageAssessment, Long> {
    Optional<RentalDamageAssessment> findByRentalId(Long rentalId);
}
