package group4.backend.soa.entity;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "rental_damage_assessments")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
@Getter
@Setter
@NoArgsConstructor
public class RentalDamageAssessment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "rental_id", unique = true, nullable = false)
    private Long rentalId;

    @Column(name = "condition_status", length = 32, nullable = false)
    private String conditionStatus;

    @Column(name = "damage_score", nullable = false)
    private int damageScore;

    @Column(name = "confidence", precision = 3, scale = 2, nullable = false)
    private BigDecimal confidence;

    @Column(name = "findings_json", columnDefinition = "TEXT", nullable = false)
    private String findingsJson;

    @Column(name = "recommendation", columnDefinition = "TEXT", nullable = false)
    private String recommendation;

    @Column(name = "model_name", length = 64, nullable = false)
    private String modelName;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
