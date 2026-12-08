package group4.backend.soa.ai.controller;

import group4.backend.soa.ai.dto.DamageAssessmentResponse;
import group4.backend.soa.ai.service.DamageAssessmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/equipment-rentals/{rentalId}/damage-assessment")
@RequiredArgsConstructor
public class DamageAssessmentController {
    private final DamageAssessmentService damageAssessmentService;

    @PostMapping
    public ResponseEntity<DamageAssessmentResponse> assessDamage(
            @PathVariable Long rentalId,
            @RequestParam(defaultValue = "false") boolean force
    ) {
        return ResponseEntity.ok(damageAssessmentService.assessDamage(rentalId, force));
    }

    @GetMapping
    public ResponseEntity<DamageAssessmentResponse> getDamageAssessment(@PathVariable Long rentalId) {
        return ResponseEntity.ok(damageAssessmentService.getAssessment(rentalId));
    }
}
