package com.example.eventmanagement.controller;

import com.example.eventmanagement.dto.UserRegistrationResponse;
import com.example.eventmanagement.entity.Registration;
import com.example.eventmanagement.service.RegistrationService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/registrations")
public class RegistrationController {

    private final RegistrationService registrationService;

    public RegistrationController(RegistrationService registrationService) {
        this.registrationService = registrationService;
    }

    // Register User for Event
    @PostMapping
    public ResponseEntity<?> registerUser(
            @RequestBody Registration registration) {

        try {
            Registration savedRegistration =
                    registrationService.registerUser(registration);

            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(savedRegistration);

        } catch (IllegalArgumentException e) {

            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("message", e.getMessage()));
        }
    }

    // Get Registrations for a Specific User
    @GetMapping("/user/{userId}")
    public ResponseEntity<?> getUserRegistrations(@PathVariable Long userId) {
        try {
            List<UserRegistrationResponse> registrations =
                    registrationService.getUserRegistrations(userId);
            return ResponseEntity.ok(registrations);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("message", e.getMessage()));
        }
    }

    // Cancel Registration
    @PutMapping("/{id}/cancel")
    public ResponseEntity<?> cancelRegistration(@PathVariable Long id) {

        try {
            Registration registration = registrationService.cancelRegistration(id);
            return ResponseEntity.ok(registration);

        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("message", e.getMessage()));
        }
    }
}
