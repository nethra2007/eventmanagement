package com.example.eventmanagement.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.LocalDate;

/**
 * Combined registration and event summary returned for a user's registrations view.
 */
@Data
@AllArgsConstructor
public class UserRegistrationResponse {
    private Long id;
    private Long userId;
    private Long eventId;
    private String status;
    private String eventName;
    private String description;
    private LocalDate eventDate;
    private int capacity;
}
