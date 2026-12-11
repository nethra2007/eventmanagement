package com.example.eventmanagement.service;

import com.example.eventmanagement.entity.Event;
import com.example.eventmanagement.repository.EventRepository;
import com.example.eventmanagement.repository.RegistrationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class EventService {

    private final EventRepository eventRepository;
    private final RegistrationRepository registrationRepository;

    public EventService(
            EventRepository eventRepository,
            RegistrationRepository registrationRepository) {
        this.eventRepository = eventRepository;
        this.registrationRepository = registrationRepository;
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

    private Event attachRegisteredCount(Event event) {
        long activeCount = registrationRepository.countByEventIdAndStatus(event.getId(), "ACTIVE");
        event.setRegisteredCount((int) activeCount);
        return event;
    }

    // Create Event
    public Event createEvent(Event event) {
        validateEvent(event);
        Event saved = eventRepository.save(event);
        return attachRegisteredCount(saved);
    }

    // Get All Events
    public List<Event> getAllEvents() {
        List<Event> events = eventRepository.findAll();
        for (Event event : events) {
            attachRegisteredCount(event);
        }
        return events;
    }

    // Get Event By ID
    public Event getEventById(Long id) {
        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Event not found"));
        return attachRegisteredCount(event);
    }

    // Update Event
    public Event updateEvent(Long id, Event event) {
        validateEvent(event);
        Event existingEvent = getEventById(id);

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
        return attachRegisteredCount(updated);
    }

    // Delete Event
    @Transactional
    public void deleteEvent(Long id) {
        Event event = getEventById(id);
        registrationRepository.deleteByEventId(id);
        eventRepository.delete(event);
    }
}
