package com.example.eventmanagement.controller;

import com.example.eventmanagement.dto.UserRegistrationResponse;
import com.example.eventmanagement.entity.Registration;
import com.example.eventmanagement.entity.User;
import com.example.eventmanagement.service.AuthTokenService;
import com.example.eventmanagement.service.RegistrationService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/registrations")
public class RegistrationController {

    private final RegistrationService registrationService;
    private final AuthTokenService authTokenService;

    public RegistrationController(
            RegistrationService registrationService,
            AuthTokenService authTokenService) {
        this.registrationService = registrationService;
        this.authTokenService = authTokenService;
    }

    // Register Authenticated User for Event
    @PostMapping
    public ResponseEntity<Registration> registerUser(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody Registration registration) {
        User currentUser = authTokenService.requireAuthenticatedUser(authorization);
        Registration savedRegistration =
                registrationService.registerUser(registration, currentUser.getId());
        return ResponseEntity.status(HttpStatus.CREATED).body(savedRegistration);
    }

    // Get Registrations for Authenticated User
    @GetMapping("/my-registrations")
    public ResponseEntity<List<UserRegistrationResponse>> getMyRegistrations(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        User currentUser = authTokenService.requireAuthenticatedUser(authorization);
        return ResponseEntity.ok(registrationService.getMyRegistrations(currentUser.getId()));
    }

    // Get Registrations for a Specific User (self-only)
    @GetMapping("/user/{userId}")
    public ResponseEntity<List<UserRegistrationResponse>> getUserRegistrations(
            @PathVariable Long userId,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        User currentUser = authTokenService.requireAuthenticatedUser(authorization);
        return ResponseEntity.ok(
                registrationService.getUserRegistrations(userId, currentUser.getId()));
    }

    // Cancel Registration (only owner of registration allowed)
    @PutMapping("/{id}/cancel")
    public ResponseEntity<Registration> cancelRegistration(
            @PathVariable Long id,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        User currentUser = authTokenService.requireAuthenticatedUser(authorization);
        Registration registration = registrationService.cancelRegistration(id, currentUser.getId());
        return ResponseEntity.ok(registration);
    }
}
