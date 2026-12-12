package com.example.eventmanagement;

import com.example.eventmanagement.controller.AgentController;
import com.example.eventmanagement.controller.ChatbotController;
import com.example.eventmanagement.controller.RegistrationController;
import com.example.eventmanagement.dto.UserRegistrationResponse;
import com.example.eventmanagement.entity.Event;
import com.example.eventmanagement.entity.Registration;
import com.example.eventmanagement.entity.User;
import com.example.eventmanagement.exception.ForbiddenException;
import com.example.eventmanagement.exception.ResourceNotFoundException;
import com.example.eventmanagement.exception.UnauthorizedException;
import com.example.eventmanagement.repository.EventRepository;
import com.example.eventmanagement.repository.RegistrationRepository;
import com.example.eventmanagement.repository.UserRepository;
import com.example.eventmanagement.service.AgentService;
import com.example.eventmanagement.service.AuthService;
import com.example.eventmanagement.service.AuthTokenService;
import com.example.eventmanagement.service.ChatbotService;
import com.example.eventmanagement.service.EventService;
import com.example.eventmanagement.service.RegistrationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EventManagementUnitTests {

    @Mock
    private UserRepository userRepository;

    @Mock
    private EventRepository eventRepository;

    @Mock
    private RegistrationRepository registrationRepository;

    @Mock
    private ChatbotService chatbotService;

    @Mock
    private AgentService agentService;

    private AuthService authService;
    private AuthTokenService authTokenService;
    private EventService eventService;
    private RegistrationService registrationService;
    private RegistrationController registrationController;
    private ChatbotController chatbotController;
    private AgentController agentController;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository);
        authTokenService = new AuthTokenService("unit-test-secret-key", userRepository);
        eventService = new EventService(eventRepository, registrationRepository, userRepository);
        registrationService = new RegistrationService(registrationRepository, userRepository, eventRepository);
        registrationController = new RegistrationController(registrationService, authTokenService);
        chatbotController = new ChatbotController(chatbotService, authTokenService);
        agentController = new AgentController(agentService, authTokenService);
    }

    private User makeUser(Long id, String name, String email) {
        User u = new User();
        u.setId(id);
        u.setName(name);
        u.setEmail(email);
        u.setPassword("secret123");
        return u;
    }

    @Test
    void signupPreventsDuplicateEmailAndNormalizesInput() {
        User existing = makeUser(1L, "Alice", "alice@example.com");
        when(userRepository.findByEmail("alice@example.com")).thenReturn(existing);

        User duplicate = makeUser(null, "Alice", "Alice@example.com");

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> authService.signup(duplicate));
        assertEquals("Email already registered", ex.getMessage());
    }

    @Test
    void loginRejectsWrongPassword() {
        User user = makeUser(1L, "Alice", "alice@example.com");
        when(userRepository.findByEmail("alice@example.com")).thenReturn(user);

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> authService.login("alice@example.com", "wrong"));
        assertEquals("Incorrect password", ex.getMessage());
    }

    @Test
    void tokenServiceIssuesAndRejectsTamperedOrMissingTokens() {
        User alice = makeUser(1L, "Alice", "alice@example.com");
        when(userRepository.findById(1L)).thenReturn(Optional.of(alice));

        String token = authTokenService.generateToken(alice);
        User verified = authTokenService.requireAuthenticatedUser("Bearer " + token);
        assertEquals(1L, verified.getId());

        assertThrows(
                UnauthorizedException.class,
                () -> authTokenService.requireAuthenticatedUser(null));

        assertThrows(
                UnauthorizedException.class,
                () -> authTokenService.requireAuthenticatedUser("Bearer tampered-token"));
    }

    @Test
    void registerUserPreventsDuplicatesAndEnforcesCapacity() {
        User user = makeUser(10L, "Bob", "bob@example.com");
        Event event = new Event();
        event.setId(20L);
        event.setEventName("Hackathon");
        event.setCapacity(1);

        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        when(eventRepository.findById(20L)).thenReturn(Optional.of(event));
        when(registrationRepository.existsByUserIdAndEventIdAndStatus(10L, 20L, "ACTIVE"))
                .thenReturn(true);

        Registration req = new Registration();
        req.setEventId(20L);

        IllegalArgumentException dupEx = assertThrows(
                IllegalArgumentException.class,
                () -> registrationService.registerUser(req, 10L));
        assertEquals("User already registered for this event", dupEx.getMessage());

        when(registrationRepository.existsByUserIdAndEventIdAndStatus(10L, 20L, "ACTIVE"))
                .thenReturn(false);
        when(registrationRepository.countByEventIdAndStatus(20L, "ACTIVE"))
                .thenReturn(1L);

        IllegalArgumentException fullEx = assertThrows(
                IllegalArgumentException.class,
                () -> registrationService.registerUser(req, 10L));
        assertEquals("Event is full", fullEx.getMessage());
    }

    @Test
    void ownershipIsEnforcedOnUpdateDeleteAndParticipants() {
        Event aliceEvent = new Event();
        aliceEvent.setId(5L);
        aliceEvent.setEventName("Alice Event");
        aliceEvent.setDescription("Desc");
        aliceEvent.setEventDate(LocalDate.of(2026, 12, 25));
        aliceEvent.setCapacity(10);
        aliceEvent.setCreatedBy(1L);

        Event legacyEvent = new Event();
        legacyEvent.setId(6L);
        legacyEvent.setEventName("Legacy Event");
        legacyEvent.setDescription("Old");
        legacyEvent.setEventDate(LocalDate.of(2026, 12, 26));
        legacyEvent.setCapacity(10);
        legacyEvent.setCreatedBy(null);

        when(eventRepository.findById(5L)).thenReturn(Optional.of(aliceEvent));
        when(eventRepository.findById(6L)).thenReturn(Optional.of(legacyEvent));

        Event updatePayload = new Event();
        updatePayload.setEventName("Hijacked");
        updatePayload.setDescription("Hijacked");
        updatePayload.setEventDate(LocalDate.of(2026, 12, 25));
        updatePayload.setCapacity(10);

        // User B (2L) cannot update, delete, or view participants of User A's event
        assertThrows(ForbiddenException.class, () -> eventService.updateEvent(5L, updatePayload, 2L));
        assertThrows(ForbiddenException.class, () -> eventService.deleteEvent(5L, 2L));
        assertThrows(ForbiddenException.class, () -> registrationService.getEventParticipants(5L, 2L));

        // Nobody can edit/delete/view participants of legacy ownerless event
        assertThrows(ForbiddenException.class, () -> eventService.updateEvent(6L, updatePayload, 1L));
        assertThrows(ForbiddenException.class, () -> registrationService.getEventParticipants(6L, 1L));
    }

    @Test
    void getMyRegistrationsReturnsJoinedEventDetails() {
        User user = makeUser(10L, "Bob", "bob@example.com");

        Registration reg = new Registration();
        reg.setId(100L);
        reg.setUserId(10L);
        reg.setEventId(20L);
        reg.setStatus("ACTIVE");

        Event event = new Event();
        event.setId(20L);
        event.setEventName("Spring Coding Fest");
        event.setDescription("Annual coding contest");
        event.setEventDate(LocalDate.of(2026, 12, 20));
        event.setCapacity(50);

        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        when(registrationRepository.findByUserIdOrderByIdDesc(10L)).thenReturn(List.of(reg));
        when(eventRepository.findById(20L)).thenReturn(Optional.of(event));

        List<UserRegistrationResponse> result = registrationService.getMyRegistrations(10L);
        assertEquals(1, result.size());
        assertEquals("Spring Coding Fest", result.get(0).getEventName());
        assertEquals("ACTIVE", result.get(0).getStatus());
    }

    @Test
    void registrationControllerEnforcesSelfCancellationAndNotFound() {
        User userA = makeUser(1L, "Alice", "alice@example.com");
        when(userRepository.findById(1L)).thenReturn(Optional.of(userA));
        String tokenA = "Bearer " + authTokenService.generateToken(userA);

        when(registrationRepository.findById(99L)).thenReturn(Optional.empty());
        assertThrows(
                ResourceNotFoundException.class,
                () -> registrationController.cancelRegistration(99L, tokenA));

        Registration userBReg = new Registration();
        userBReg.setId(55L);
        userBReg.setUserId(2L);
        userBReg.setEventId(20L);
        userBReg.setStatus("ACTIVE");
        when(registrationRepository.findById(55L)).thenReturn(Optional.of(userBReg));

        assertThrows(
                ForbiddenException.class,
                () -> registrationController.cancelRegistration(55L, tokenA));
    }

    @Test
    void chatbotAndAgentControllersForwardAuthorizedRequests() {
        User alice = makeUser(1L, "Alice", "alice@example.com");
        when(userRepository.findById(1L)).thenReturn(Optional.of(alice));
        String authHeader = "Bearer " + authTokenService.generateToken(alice);

        Map<String, Object> chatExpected = Map.of(
                "answer", "A hackathon is a collaborative coding event.",
                "foundInDocuments", false,
                "sources", List.of()
        );
        when(chatbotService.askQuestion("What is a hackathon?", null)).thenReturn(chatExpected);

        ResponseEntity<?> chatResp = chatbotController.askQuestion(Map.of("question", "What is a hackathon?"));
        assertEquals(HttpStatus.OK, chatResp.getStatusCode());

        Map<String, Object> agentExpected = Map.of(
                "answer", "Here are the available events.",
                "toolsUsed", List.of("get_all_events"),
                "foundInDocuments", false,
                "sources", List.of()
        );
        when(agentService.chat(alice, authHeader, "Show me all events", null, null)).thenReturn(agentExpected);

        ResponseEntity<?> agentResp = agentController.chat(authHeader, Map.of("message", "Show me all events"));
        assertEquals(HttpStatus.OK, agentResp.getStatusCode());
        assertEquals(agentExpected, agentResp.getBody());
    }
}
