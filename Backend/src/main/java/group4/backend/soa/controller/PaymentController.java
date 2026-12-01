package group4.backend.soa.controller;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.entity.Payment;
import group4.backend.soa.error.ApiErrorResponse.FieldError;
import group4.backend.soa.error.ApiException;
import group4.backend.soa.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;
    private final AccessRules access;

    @GetMapping("/{id}")
    public ResponseEntity<Payment> getPaymentById(@PathVariable Long id) {
        Payment payment = paymentService.getPaymentById(id);
        access.requireBookingAccess(payment.getBooking());
        return ResponseEntity.ok(payment);
    }

    @RequestMapping(path = "/{id}/confirm", method = {RequestMethod.POST, RequestMethod.PATCH})
    public ResponseEntity<Payment> confirmPayment(
            @PathVariable Long id,
            @RequestBody(required = false) ConfirmInput input) {
        Payment payment = paymentService.getPaymentById(id);
        access.requireBookingOwner(payment.getBooking());
        String ref = input == null ? null : input.transactionRef();
        if (ref != null && ref.strip().length() > 100) {
            String message = "transactionRef must not exceed 100 characters.";
            throw ApiException.badRequest("VALIDATION_ERROR", message,
                    FieldError.of("transactionRef", "Size", message, ref));
        }
        return ResponseEntity.ok(paymentService.confirmPayment(id, ref));
    }

    @RequestMapping(path = "/{id}/cancel", method = {RequestMethod.POST, RequestMethod.PATCH})
    public ResponseEntity<Payment> cancelPayment(@PathVariable Long id) {
        Payment payment = paymentService.getPaymentById(id);
        access.requireBookingAccess(payment.getBooking());
        return ResponseEntity.ok(paymentService.cancelPayment(id));
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ConfirmInput(String transactionRef) {}
}
