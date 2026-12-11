package com.example.eventmanagement.service;

import com.example.eventmanagement.dto.UserRegistrationResponse;
import com.example.eventmanagement.entity.Event;
import com.example.eventmanagement.entity.Registration;
import com.example.eventmanagement.entity.User;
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

    // Register User for Event
    public Registration registerUser(Registration registration) {
        if (registration == null || registration.getUserId() == null || registration.getEventId() == null) {
            throw new IllegalArgumentException("User ID and Event ID are required");
        }

        Long userId = registration.getUserId();
        Long eventId = registration.getEventId();

        userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new IllegalArgumentException("Event not found"));

        // Check duplicate registration
        if (registrationRepository.existsByUserIdAndEventIdAndStatus(userId, eventId, "ACTIVE")) {
            throw new IllegalArgumentException("User already registered for this event");
        }

        // Check event capacity
        long registeredCount = registrationRepository.countByEventIdAndStatus(eventId, "ACTIVE");
        if (registeredCount >= event.getCapacity()) {
            throw new IllegalArgumentException("Event is full");
        }

        Registration newRegistration = new Registration();
        newRegistration.setUserId(userId);
        newRegistration.setEventId(eventId);
        newRegistration.setStatus("ACTIVE");

        return registrationRepository.save(newRegistration);
    }

    // Cancel Registration
    public Registration cancelRegistration(Long id) {
        Registration registration = registrationRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Registration not found"));

        if ("CANCELLED".equals(registration.getStatus())) {
            throw new IllegalArgumentException("Registration already cancelled");
        }

        registration.setStatus("CANCELLED");

        return registrationRepository.save(registration);
    }

    // Get Event Participants
    public List<User> getEventParticipants(Long eventId) {
        eventRepository.findById(eventId)
                .orElseThrow(() -> new IllegalArgumentException("Event not found"));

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

    // Get Registrations for a Specific User
    public List<UserRegistrationResponse> getUserRegistrations(Long userId) {
        userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        List<Registration> registrations = registrationRepository.findByUserIdOrderByIdDesc(userId);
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
}
