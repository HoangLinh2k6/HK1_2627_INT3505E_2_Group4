package group4.backend.soa.repository;

import group4.backend.soa.entity.RentalPhoto;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RentalPhotoRepository extends JpaRepository<RentalPhoto, Long> {
    List<RentalPhoto> findByRentalId(Long rentalId);
}
