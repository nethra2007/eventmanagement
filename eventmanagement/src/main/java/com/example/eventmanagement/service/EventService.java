package com.example.eventmanagement.service;

import com.example.eventmanagement.entity.Event;
import com.example.eventmanagement.entity.User;
import com.example.eventmanagement.exception.ForbiddenException;
import com.example.eventmanagement.exception.ResourceNotFoundException;
import com.example.eventmanagement.repository.EventRepository;
import com.example.eventmanagement.repository.RegistrationRepository;
import com.example.eventmanagement.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class EventService {

    private final EventRepository eventRepository;
    private final RegistrationRepository registrationRepository;
    private final UserRepository userRepository;

    public EventService(
            EventRepository eventRepository,
            RegistrationRepository registrationRepository,
            UserRepository userRepository) {
        this.eventRepository = eventRepository;
        this.registrationRepository = registrationRepository;
        this.userRepository = userRepository;
    }

    private void validateEvent(Event event) {
        if (event == null) {
            throw new IllegalArgumentException("Event details are required");
        }
        if (event.getEventName() == null || event.getEventName().trim().isEmpty()) {
            throw new IllegalArgumentException("Event name is required");
        }
        if (event.getDescription() == null || event.getDescription().trim().isEmpty()) {
            throw new IllegalArgumentException("Event description is required");
        }
        if (event.getEventDate() == null) {
            throw new IllegalArgumentException("Event date is required");
        }
        if (event.getCapacity() <= 0) {
            throw new IllegalArgumentException("Event capacity must be greater than zero");
        }
        event.setEventName(event.getEventName().trim());
        event.setDescription(event.getDescription().trim());
    }

    private Event enrichEvent(Event event) {
        long activeCount = registrationRepository.countByEventIdAndStatus(event.getId(), "ACTIVE");
        event.setRegisteredCount((int) activeCount);

        if (event.getCreatedBy() != null) {
            String creator = userRepository.findById(event.getCreatedBy())
                    .map(User::getName)
                    .orElse(null);
            event.setCreatorName(creator);
        } else {
            event.setCreatorName(null);
        }

        return event;
    }

    private void verifyOwner(Event event, Long authenticatedUserId) {
        if (authenticatedUserId == null
                || event.getCreatedBy() == null
                || !event.getCreatedBy().equals(authenticatedUserId)) {
            throw new ForbiddenException("You are not authorized to manage this event");
        }
    }

    // Create Event owned by the authenticated user
    public Event createEvent(Event event, Long creatorUserId) {
        validateEvent(event);

        Event toSave = new Event();
        toSave.setEventName(event.getEventName());
        toSave.setDescription(event.getDescription());
        toSave.setEventDate(event.getEventDate());
        toSave.setCapacity(event.getCapacity());
        toSave.setCreatedBy(creatorUserId);

        Event saved = eventRepository.save(toSave);
        return enrichEvent(saved);
    }

    // Get All Events (visible to all users)
    public List<Event> getAllEvents() {
        List<Event> events = eventRepository.findAll();
        for (Event event : events) {
            enrichEvent(event);
        }
        return events;
    }

    // Get Events Created By Authenticated User
    public List<Event> getMyEvents(Long creatorUserId) {
        List<Event> events = eventRepository.findByCreatedByOrderByIdDesc(creatorUserId);
        for (Event event : events) {
            enrichEvent(event);
        }
        return events;
    }

    // Get Event By ID
    public Event getEventById(Long id) {
        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));
        return enrichEvent(event);
    }

    // Update Event (only creator allowed)
    public Event updateEvent(Long id, Event event, Long authenticatedUserId) {
        validateEvent(event);
        Event existingEvent = eventRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));

        verifyOwner(existingEvent, authenticatedUserId);

        long activeCount = registrationRepository.countByEventIdAndStatus(id, "ACTIVE");
        if (event.getCapacity() < activeCount) {
            throw new IllegalArgumentException(
                    "Capacity cannot be less than current active registrations (" + activeCount + ")");
        }

        existingEvent.setEventName(event.getEventName());
        existingEvent.setDescription(event.getDescription());
        existingEvent.setEventDate(event.getEventDate());
        existingEvent.setCapacity(event.getCapacity());

        Event updated = eventRepository.save(existingEvent);
        return enrichEvent(updated);
    }

    // Delete Event (only creator allowed)
    @Transactional
    public void deleteEvent(Long id, Long authenticatedUserId) {
        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));

        verifyOwner(event, authenticatedUserId);

        registrationRepository.deleteByEventId(id);
        eventRepository.delete(event);
    }
}
