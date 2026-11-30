
package com.example.eventmanagement.controller;

import com.example.eventmanagement.entity.Registration;
import com.example.eventmanagement.service.RegistrationService;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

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
                    .body(e.getMessage());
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
                .body(e.getMessage());
    }
}
}
