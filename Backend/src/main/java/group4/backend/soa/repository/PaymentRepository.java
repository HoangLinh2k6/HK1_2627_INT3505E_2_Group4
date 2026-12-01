package group4.backend.soa.repository;

import group4.backend.soa.entity.Payment;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    // Fetch booking and nested associations in a single query to avoid N+1 during serialization
    @Override
    @EntityGraph(attributePaths = {"booking", "booking.user", "booking.court", "booking.court.venue", "booking.court.venue.owner", "booking.court.sportType"})
    List<Payment> findAll();

    @Override
    @EntityGraph(attributePaths = {"booking", "booking.user", "booking.court", "booking.court.venue", "booking.court.venue.owner", "booking.court.sportType"})
    Optional<Payment> findById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select p from Payment p
            join fetch p.booking b
            join fetch b.user
            join fetch b.court c
            join fetch c.venue v
            join fetch v.owner
            join fetch c.sportType
            where p.id = :id
            """)
    Optional<Payment> lockById(Long id);

    @EntityGraph(attributePaths = {"booking", "booking.user", "booking.court", "booking.court.venue", "booking.court.venue.owner", "booking.court.sportType"})
    List<Payment> findByBookingId(Long bookingId);

    @EntityGraph(attributePaths = {"booking", "booking.user", "booking.court", "booking.court.venue", "booking.court.venue.owner", "booking.court.sportType"})
    Optional<Payment> findByBookingIdAndRequestKey(Long bookingId, String requestKey);

    Optional<Payment> findByTransactionRef(String transactionRef);
}
