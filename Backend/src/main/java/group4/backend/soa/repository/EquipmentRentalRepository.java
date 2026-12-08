package group4.backend.soa.repository;

import group4.backend.soa.entity.EquipmentRental;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EquipmentRentalRepository extends JpaRepository<EquipmentRental, Long> {
    @EntityGraph(attributePaths = {"asset", "asset.venue", "asset.venue.owner", "addonOrder"})
    Optional<EquipmentRental> findWithDetailsById(Long id);
}
