package com.example.eventmanagement.service;

import com.example.eventmanagement.dto.UserRegistrationResponse;
import com.example.eventmanagement.entity.Event;
import com.example.eventmanagement.entity.Registration;
import com.example.eventmanagement.entity.User;
import com.example.eventmanagement.exception.ForbiddenException;
import com.example.eventmanagement.exception.ResourceNotFoundException;
import com.example.eventmanagement.repository.EventRepository;
import com.example.eventmanagement.repository.RegistrationRepository;
import com.example.eventmanagement.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class RegistrationService {

    private final RegistrationRepository registrationRepository;
    private final UserRepository userRepository;
    private final EventRepository eventRepository;

    public RegistrationService(
            RegistrationRepository registrationRepository,
            UserRepository userRepository,
            EventRepository eventRepository) {

        this.registrationRepository = registrationRepository;
        this.userRepository = userRepository;
        this.eventRepository = eventRepository;
    }

    // Register Authenticated User for Event
    public Registration registerUser(Registration registration, Long authenticatedUserId) {
        if (registration == null || registration.getEventId() == null) {
            throw new IllegalArgumentException("Event ID is required");
        }
        if (registration.getUserId() != null && !registration.getUserId().equals(authenticatedUserId)) {
            throw new ForbiddenException("You cannot register on behalf of another user");
        }

        Long eventId = registration.getEventId();

        userRepository.findById(authenticatedUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));

        // Check duplicate registration
        if (registrationRepository.existsByUserIdAndEventIdAndStatus(authenticatedUserId, eventId, "ACTIVE")) {
            throw new IllegalArgumentException("User already registered for this event");
        }

        // Check event capacity
        long registeredCount = registrationRepository.countByEventIdAndStatus(eventId, "ACTIVE");
        if (registeredCount >= event.getCapacity()) {
            throw new IllegalArgumentException("Event is full");
        }

        Registration newRegistration = new Registration();
        newRegistration.setUserId(authenticatedUserId);
        newRegistration.setEventId(eventId);
        newRegistration.setStatus("ACTIVE");

        return registrationRepository.save(newRegistration);
    }

    // Cancel Registration (only owner of registration allowed)
    public Registration cancelRegistration(Long id, Long authenticatedUserId) {
        Registration registration = registrationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found"));

        if (registration.getUserId() == null || !registration.getUserId().equals(authenticatedUserId)) {
            throw new ForbiddenException("You can only cancel your own registrations");
        }

        if ("CANCELLED".equals(registration.getStatus())) {
            throw new IllegalArgumentException("Registration already cancelled");
        }

        registration.setStatus("CANCELLED");

        return registrationRepository.save(registration);
    }

    // Get Event Participants (only event creator allowed)
    public List<User> getEventParticipants(Long eventId, Long authenticatedUserId) {
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));

        if (event.getCreatedBy() == null || !event.getCreatedBy().equals(authenticatedUserId)) {
            throw new ForbiddenException("Only the event creator can view participants for this event");
        }

        List<Registration> activeRegistrations =
                registrationRepository.findByEventIdAndStatus(eventId, "ACTIVE");

        List<User> participants = new ArrayList<>();

        for (Registration r : activeRegistrations) {
            if (r.getUserId() != null) {
                userRepository.findById(r.getUserId())
                        .ifPresent(participants::add);
            }
        }

        return participants;
    }

    // Get Registrations for Authenticated User
    public List<UserRegistrationResponse> getMyRegistrations(Long authenticatedUserId) {
        userRepository.findById(authenticatedUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        List<Registration> registrations = registrationRepository.findByUserIdOrderByIdDesc(authenticatedUserId);
        List<UserRegistrationResponse> responses = new ArrayList<>();

        for (Registration reg : registrations) {
            Event event = reg.getEventId() != null
                    ? eventRepository.findById(reg.getEventId()).orElse(null)
                    : null;

            responses.add(new UserRegistrationResponse(
                    reg.getId(),
                    reg.getUserId(),
                    reg.getEventId(),
                    reg.getStatus(),
                    event != null ? event.getEventName() : "Event removed",
                    event != null ? event.getDescription() : "",
                    event != null ? event.getEventDate() : null,
                    event != null ? event.getCapacity() : 0
            ));
        }

        return responses;
    }

    // Get Registrations for a Specific User ID (enforces self-only access)
    public List<UserRegistrationResponse> getUserRegistrations(Long targetUserId, Long authenticatedUserId) {
        if (!targetUserId.equals(authenticatedUserId)) {
            throw new ForbiddenException("You can only view your own registrations");
        }
        return getMyRegistrations(authenticatedUserId);
    }
}
