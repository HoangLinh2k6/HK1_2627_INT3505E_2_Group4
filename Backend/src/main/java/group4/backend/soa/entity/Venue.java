package group4.backend.soa.entity;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import group4.backend.soa.enums.VenueStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalTime;
import java.util.List;

@Entity
@Table(name = "venues")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
@Getter
@Setter
@NoArgsConstructor
public class Venue {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    @JsonIgnoreProperties({"email", "phone", "role", "passwordHash", "hibernateLazyInitializer", "handler"})
    private User owner;

    @Column(nullable = false)
    private String name;

    private String address;
    private String district;
    private String city;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "open_time")
    private LocalTime openTime;

    @Column(name = "close_time")
    private LocalTime closeTime;

    @Enumerated(EnumType.STRING)
    private VenueStatus status;

    @Convert(converter = StringListConverter.class)
    @Column(length = 255)
    private List<String> amenities;

    @Column(name = "image_key", length = 64)
    private String imageKey;
}
