
package com.example.eventmanagement.entity;

import jakarta.persistence.*;
import lombok.Data;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDate;

@Entity
@Table(name = "events")
@Data
public class Event {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String eventName;

    @Column(length = 2000)
    private String description;

    private LocalDate eventDate;

    private int capacity;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private Long createdBy;

    @Transient
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String creatorName;

    @Transient
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private int registeredCount;
}
