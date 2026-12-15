package group4.backend.soa.controller;

import group4.backend.soa.auth.AccessRules;
import group4.backend.soa.auth.AuthController.Data;
import group4.backend.soa.dto.OwnerUpgradeResponse;
import group4.backend.soa.enums.OwnerRequestStatus;
import group4.backend.soa.service.OwnerUpgradeService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/owner-requests")
@RequiredArgsConstructor
public class OwnerUpgradeController {
    private final OwnerUpgradeService service;
    private final AccessRules access;

    @PostMapping
    public ResponseEntity<Data<OwnerUpgradeResponse>> submit(@Valid @RequestBody SubmitInput input) {
        var created = service.submit(
                access.userId(),
                input.businessName(),
                input.phone(),
                input.note(),
                input.idCardNumber(),
                input.businessLicenseNumber(),
                input.sportsLicenseNumber(),
                input.bankName(),
                input.bankAccountNumber(),
                input.bankAccountHolder()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(new Data<>(created));
    }

    @GetMapping("/me")
    public Data<List<OwnerUpgradeResponse>> listMine() {
        return new Data<>(service.listMine(access.userId()));
    }

    @GetMapping
    public Data<List<OwnerUpgradeResponse>> listForAdmin(
            @RequestParam(required = false) OwnerRequestStatus status) {
        return new Data<>(service.listForAdmin(status));
    }

    @PostMapping("/{id}/approve")
    public Data<OwnerUpgradeResponse> approve(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ReviewInput input) {
        String note = input == null ? null : input.reviewNote();
        return new Data<>(service.approve(id, access.userId(), note));
    }

    @PostMapping("/{id}/reject")
    public Data<OwnerUpgradeResponse> reject(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ReviewInput input) {
        String note = input == null ? null : input.reviewNote();
        return new Data<>(service.reject(id, access.userId(), note));
    }

    public record SubmitInput(
            @NotBlank(message = "Business name is required.")
            @Size(min = 2, max = 160, message = "Business name must be between 2 and 160 characters.")
            String businessName,
            @NotBlank(message = "Phone number is required.")
            @Pattern(regexp = "0[0-9]{9}", message = "Phone number must be 10 digits starting with 0 (e.g. 0901234567).")
            String phone,
            @Size(max = 500, message = "Note must not exceed 500 characters.")
            String note,
            @Pattern(regexp = "^\\d{12}$", message = "ID card number (CCCD) must be exactly 12 digits.")
            String idCardNumber,
            @Size(min = 5, max = 64, message = "Business license or tax number must be between 5 and 64 characters.")
            String businessLicenseNumber,
            @Size(max = 64, message = "Sports license number must not exceed 64 characters.")
            String sportsLicenseNumber,
            @Size(max = 100, message = "Bank name must not exceed 100 characters.")
            String bankName,
            @Pattern(regexp = "^\\d{6,20}$", message = "Bank account number must be 6 to 20 digits.")
            String bankAccountNumber,
            @Size(max = 120, message = "Bank account holder must not exceed 120 characters.")
            String bankAccountHolder
    ) {}

    public record ReviewInput(
            @Size(max = 500, message = "Review note must not exceed 500 characters.")
            String reviewNote
    ) {}
}
