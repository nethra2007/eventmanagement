package com.example.eventmanagement.controller;

import com.example.eventmanagement.entity.Event;
import com.example.eventmanagement.entity.User;
import com.example.eventmanagement.service.AuthTokenService;
import com.example.eventmanagement.service.EventService;
import com.example.eventmanagement.service.RegistrationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/events")
public class EventController {

    private final EventService eventService;
    private final RegistrationService registrationService;
    private final AuthTokenService authTokenService;

    public EventController(
            EventService eventService,
            RegistrationService registrationService,
            AuthTokenService authTokenService) {

        this.eventService = eventService;
        this.registrationService = registrationService;
        this.authTokenService = authTokenService;
    }

    // Create Event (owner is always the authenticated user)
    @PostMapping
    public Event createEvent(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody Event event) {
        User currentUser = authTokenService.requireAuthenticatedUser(authorization);
        return eventService.createEvent(event, currentUser.getId());
    }

    // Get All Events (visible to all users)
    @GetMapping
    public List<Event> getAllEvents() {
        return eventService.getAllEvents();
    }

    // Get Events Created By Authenticated User
    @GetMapping("/my-events")
    public List<Event> getMyEvents(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        User currentUser = authTokenService.requireAuthenticatedUser(authorization);
        return eventService.getMyEvents(currentUser.getId());
    }

    // Get Event By ID
    @GetMapping("/{id}")
    public Event getEventById(@PathVariable Long id) {
        return eventService.getEventById(id);
    }

    // Update Event (only event creator allowed)
    @PutMapping("/{id}")
    public Event updateEvent(
            @PathVariable Long id,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody Event event) {
        User currentUser = authTokenService.requireAuthenticatedUser(authorization);
        return eventService.updateEvent(id, event, currentUser.getId());
    }

    // Delete Event (only event creator allowed)
    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, String>> deleteEvent(
            @PathVariable Long id,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        User currentUser = authTokenService.requireAuthenticatedUser(authorization);
        eventService.deleteEvent(id, currentUser.getId());
        return ResponseEntity.ok(Map.of("message", "Event deleted successfully"));
    }

    // Get Event Participants (only event creator allowed)
    @GetMapping("/{id}/participants")
    public ResponseEntity<List<User>> getEventParticipants(
            @PathVariable Long id,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        User currentUser = authTokenService.requireAuthenticatedUser(authorization);
        List<User> participants = registrationService.getEventParticipants(id, currentUser.getId());
        return ResponseEntity.ok(participants);
    }
}
