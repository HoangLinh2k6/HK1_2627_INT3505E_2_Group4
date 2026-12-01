package group4.backend.soa.service;

import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.entity.AddonOrder;
import group4.backend.soa.entity.Booking;
import group4.backend.soa.entity.Payment;
import group4.backend.soa.enums.BookingStatus;
import group4.backend.soa.enums.PaymentMethod;
import group4.backend.soa.enums.PaymentStatus;
import group4.backend.soa.error.ApiException;
import group4.backend.soa.repository.AddonStore;
import group4.backend.soa.repository.BookingRepository;
import group4.backend.soa.repository.PaymentRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.ZoneOffset;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PaymentService {
    private final PaymentRepository paymentRepository;
    private final BookingRepository bookingRepository;
    private final AddonStore addonStore;
    private final CourtSchedule schedule;
    private final EntityManager entities;

    public List<Payment> getPaymentsByBookingId(Long bookingId) {
        List<Payment> payments = paymentRepository.findByBookingId(bookingId);
        if (payments.isEmpty()) {
            throw ApiException.notFound("PAYMENTS_NOT_FOUND",
                    "No payment records found for booking #" + bookingId + ".");
        }
        return payments;
    }

    public Payment createPayment(Payment payment) {
        if (payment.getStatus() == null) {
            payment.setStatus(payment.getPaidAt() != null ? PaymentStatus.SUCCEEDED : PaymentStatus.PENDING);
        }
        if (payment.getCreatedAt() == null) {
            payment.setCreatedAt(schedule.now());
        }
        return paymentRepository.save(payment);
    }

    public Payment getPaymentById(Long id) {
        return paymentRepository.findById(id)
                .orElseThrow(() -> AccessRules.notFound("Payment", id));
    }

    // Creates or replays a payment attempt covering court fee plus delivered add-on services minus already-paid amounts.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Payment initiatePayment(Long bookingId, PaymentMethod method, String requestKey) {
        Booking booking = bookingRepository.lockById(bookingId)
                .orElseThrow(() -> AccessRules.notFound("Booking", bookingId));
        entities.refresh(booking);

        if (requestKey != null) {
            var existingOpt = paymentRepository.findByBookingIdAndRequestKey(bookingId, requestKey);
            if (existingOpt.isPresent()) {
                Payment existing = existingOpt.get();
                if (existing.getMethod() != method) {
                    throw ApiException.conflict("IDEMPOTENCY_KEY_CONFLICT",
                            "Idempotency-Key '" + requestKey + "' was already used for another payment method on booking #"
                                    + bookingId + ". Use a new key for a different payment method.");
                }
                return existing;
            }
        }

        if (booking.getStatus() != BookingStatus.CONFIRMED && booking.getStatus() != BookingStatus.COMPLETED) {
            throw ApiException.conflict("INVALID_BOOKING_STATUS",
                    "Booking #" + bookingId + " cannot be paid because its current status is "
                            + booking.getStatus() + " (only CONFIRMED or COMPLETED bookings can be paid).");
        }

        BigDecimal deliveredAddons = addonStore.orders(bookingId).stream()
                .filter(order -> order.getDeliveredAt() != null)
                .map(AddonOrder::total)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalBill = booking.getTotalPrice().add(deliveredAddons);

        List<Payment> history = paymentRepository.findByBookingId(bookingId);
        BigDecimal paidSum = history.stream()
                .filter(p -> p.getStatus() == PaymentStatus.SUCCEEDED)
                .map(Payment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal outstanding = totalBill.subtract(paidSum);
        if (outstanding.signum() <= 0) {
            throw ApiException.conflict("ALREADY_PAID",
                    "Booking #" + bookingId + " is already paid in full (" + totalBill + " VND).");
        }

        var pending = history.stream()
                .filter(p -> p.getStatus() == PaymentStatus.PENDING)
                .findFirst();
        if (pending.isPresent()) {
            throw ApiException.conflict("PAYMENT_ALREADY_PENDING",
                    "Booking #" + bookingId + " already has a pending payment #" + pending.get().getId()
                            + ". Confirm or cancel it before creating a new payment attempt.");
        }

        Payment payment = new Payment();
        payment.setBooking(booking);
        payment.setAmount(outstanding);
        payment.setMethod(method);
        payment.setStatus(PaymentStatus.PENDING);
        payment.setCreatedAt(schedule.now());
        payment.setRequestKey(requestKey);
        return paymentRepository.save(payment);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Payment confirmPayment(Long paymentId, String transactionRef) {
        Payment payment = paymentRepository.lockById(paymentId)
                .orElseThrow(() -> AccessRules.notFound("Payment", paymentId));
        entities.refresh(payment);

        Booking booking = bookingRepository.lockById(payment.getBooking().getId())
                .orElseThrow(() -> AccessRules.notFound("Booking", payment.getBooking().getId()));
        entities.refresh(booking);

        if (payment.getStatus() == PaymentStatus.SUCCEEDED) {
            return payment;
        }
        if (payment.getStatus() == PaymentStatus.FAILED) {
            throw ApiException.conflict("INVALID_PAYMENT_STATUS",
                    "Payment #" + paymentId + " was cancelled/failed and cannot be confirmed.");
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED && booking.getStatus() != BookingStatus.COMPLETED) {
            throw ApiException.conflict("INVALID_BOOKING_STATUS",
                    "Payment #" + paymentId + " cannot be confirmed because booking #" + booking.getId()
                            + " has status " + booking.getStatus() + ".");
        }

        var now = schedule.now();
        payment.setStatus(PaymentStatus.SUCCEEDED);
        payment.setPaidAt(now);
        if (transactionRef != null && !transactionRef.isBlank()) {
            payment.setTransactionRef(transactionRef.strip());
        } else if (payment.getTransactionRef() == null || payment.getTransactionRef().isBlank()) {
            long epoch = now.toEpochSecond(ZoneOffset.ofHours(7));
            payment.setTransactionRef(payment.getMethod().name() + "-" + payment.getId() + "-" + epoch);
        }
        return paymentRepository.save(payment);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Payment cancelPayment(Long paymentId) {
        Payment payment = paymentRepository.lockById(paymentId)
                .orElseThrow(() -> AccessRules.notFound("Payment", paymentId));
        entities.refresh(payment);

        if (payment.getStatus() == PaymentStatus.FAILED) {
            return payment;
        }
        if (payment.getStatus() == PaymentStatus.SUCCEEDED) {
            throw ApiException.conflict("PAYMENT_ALREADY_SUCCEEDED",
                    "Payment #" + paymentId + " has already succeeded and cannot be cancelled.");
        }
        payment.setStatus(PaymentStatus.FAILED);
        return paymentRepository.save(payment);
    }
}
