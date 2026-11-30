
package com.example.eventmanagement.service;

import com.example.eventmanagement.entity.Registration;
import com.example.eventmanagement.entity.Event;
import com.example.eventmanagement.entity.User;

import com.example.eventmanagement.repository.RegistrationRepository;
import com.example.eventmanagement.repository.UserRepository;
import com.example.eventmanagement.repository.EventRepository;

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

        Long userId = registration.getUserId();
        Long eventId = registration.getEventId();

        userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new IllegalArgumentException("Event not found"));

        List<Registration> registrations = registrationRepository.findAll();

        // Check duplicate registration
        for (Registration r : registrations) {

            if (r.getUserId().equals(userId)
                    && r.getEventId().equals(eventId)
                    && "ACTIVE".equals(r.getStatus())) {

                throw new IllegalArgumentException(
                        "User already registered for this event");
            }
        }

        // Check event capacity
        int registeredCount = 0;

        for (Registration r : registrations) {

            if (r.getEventId().equals(eventId)
                    && "ACTIVE".equals(r.getStatus())) {

                registeredCount++;
            }
        }

        if (registeredCount >= event.getCapacity()) {
            throw new IllegalArgumentException("Event is full");
        }

        registration.setStatus("ACTIVE");

        return registrationRepository.save(registration);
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

        List<Registration> registrations = registrationRepository.findAll();

        List<User> participants = new ArrayList<>();

        for (Registration r : registrations) {

            if (r.getEventId().equals(eventId)
                    && "ACTIVE".equals(r.getStatus())) {

                userRepository.findById(r.getUserId())
                        .ifPresent(participants::add);
            }
        }

        return participants;
    }
}
