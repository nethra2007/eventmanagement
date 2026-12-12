package com.example.eventmanagement;

import com.example.eventmanagement.controller.AgentController;
import com.example.eventmanagement.controller.ChatbotController;
import com.example.eventmanagement.controller.RegistrationController;
import com.example.eventmanagement.dto.UserRegistrationResponse;
import com.example.eventmanagement.entity.Event;
import com.example.eventmanagement.entity.Registration;
import com.example.eventmanagement.entity.User;
import com.example.eventmanagement.repository.EventRepository;
import com.example.eventmanagement.repository.RegistrationRepository;
import com.example.eventmanagement.repository.UserRepository;
import com.example.eventmanagement.service.AgentService;
import com.example.eventmanagement.service.AuthService;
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
    private EventService eventService;
    private RegistrationService registrationService;
    private RegistrationController registrationController;
    private ChatbotController chatbotController;
    private AgentController agentController;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository);
        eventService = new EventService(eventRepository, registrationRepository);
        registrationService = new RegistrationService(registrationRepository, userRepository, eventRepository);
        registrationController = new RegistrationController(registrationService);
        chatbotController = new ChatbotController(chatbotService);
        agentController = new AgentController(agentService);
    }

    @Test
    void signupPreventsDuplicateEmailAndNormalizesInput() {
        User existing = new User();
        existing.setId(1L);
        existing.setEmail("alice@example.com");
        when(userRepository.findByEmail("alice@example.com")).thenReturn(existing);

        User duplicate = new User();
        duplicate.setName("Alice");
        duplicate.setEmail("Alice@example.com");
        duplicate.setPassword("secret");

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> authService.signup(duplicate));
        assertEquals("Email already registered", ex.getMessage());
    }

    @Test
    void loginRejectsWrongPassword() {
        User user = new User();
        user.setId(1L);
        user.setName("Alice");
        user.setEmail("alice@example.com");
        user.setPassword("secret123");
        when(userRepository.findByEmail("alice@example.com")).thenReturn(user);

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> authService.login("alice@example.com", "wrong"));
        assertEquals("Incorrect password", ex.getMessage());
    }

    @Test
    void registerUserPreventsDuplicatesAndEnforcesCapacity() {
        User user = new User();
        user.setId(10L);
        Event event = new Event();
        event.setId(20L);
        event.setEventName("Hackathon");
        event.setCapacity(1);

        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        when(eventRepository.findById(20L)).thenReturn(Optional.of(event));
        when(registrationRepository.existsByUserIdAndEventIdAndStatus(10L, 20L, "ACTIVE"))
                .thenReturn(true);

        Registration req = new Registration();
        req.setUserId(10L);
        req.setEventId(20L);

        IllegalArgumentException dupEx = assertThrows(
                IllegalArgumentException.class,
                () -> registrationService.registerUser(req));
        assertEquals("User already registered for this event", dupEx.getMessage());

        when(registrationRepository.existsByUserIdAndEventIdAndStatus(10L, 20L, "ACTIVE"))
                .thenReturn(false);
        when(registrationRepository.countByEventIdAndStatus(20L, "ACTIVE"))
                .thenReturn(1L);

        IllegalArgumentException fullEx = assertThrows(
                IllegalArgumentException.class,
                () -> registrationService.registerUser(req));
        assertEquals("Event is full", fullEx.getMessage());
    }

    @Test
    void getUserRegistrationsReturnsJoinedEventDetails() {
        User user = new User();
        user.setId(10L);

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

        List<UserRegistrationResponse> result = registrationService.getUserRegistrations(10L);
        assertEquals(1, result.size());
        assertEquals("Spring Coding Fest", result.get(0).getEventName());
        assertEquals("ACTIVE", result.get(0).getStatus());
    }

    @Test
    void updateEventRejectsCapacityLowerThanActiveRegistrations() {
        Event existing = new Event();
        existing.setId(5L);
        existing.setEventName("Workshop");
        existing.setDescription("Intro");
        existing.setEventDate(LocalDate.of(2026, 12, 25));
        existing.setCapacity(10);

        when(eventRepository.findById(5L)).thenReturn(Optional.of(existing));
        when(registrationRepository.countByEventIdAndStatus(5L, "ACTIVE")).thenReturn(4L);

        Event update = new Event();
        update.setEventName("Workshop");
        update.setDescription("Intro");
        update.setEventDate(LocalDate.of(2026, 12, 25));
        update.setCapacity(2);

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> eventService.updateEvent(5L, update));
        assertTrue(ex.getMessage().contains("Capacity cannot be less than current active registrations"));
    }

    @Test
    void registrationControllerReturnsJsonErrorMap() {
        when(registrationRepository.findById(99L)).thenReturn(Optional.empty());
        ResponseEntity<?> response = registrationController.cancelRegistration(99L);
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertTrue(response.getBody() instanceof Map);
        assertEquals("Registration not found", ((Map<?, ?>) response.getBody()).get("message"));
    }

    @Test
    void chatbotControllerForwardsQuestion() {
        Map<String, Object> expected = Map.of(
                "answer", "A hackathon is a collaborative coding event.",
                "foundInDocuments", false,
                "sources", List.of()
        );
        when(chatbotService.askQuestion("What is a hackathon?", null)).thenReturn(expected);

        ResponseEntity<?> response = chatbotController.askQuestion(Map.of("question", "What is a hackathon?"));
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(expected, response.getBody());
    }

    @Test
    void agentControllerForwardsChatAndConfirmation() {
        Map<String, Object> chatExpected = Map.of(
                "answer", "Here are the available events.",
                "toolsUsed", List.of("get_all_events"),
                "foundInDocuments", false,
                "sources", List.of()
        );
        when(agentService.chat(1L, "Show me all events", null, null)).thenReturn(chatExpected);

        ResponseEntity<?> chatResp = agentController.chat(1L, Map.of("message", "Show me all events"));
        assertEquals(HttpStatus.OK, chatResp.getStatusCode());
        assertEquals(chatExpected, chatResp.getBody());

        Map<String, Object> confirmExpected = Map.of(
                "answer", "Confirmed!",
                "executed", true
        );
        when(agentService.confirm(1L, "abc123", "confirm")).thenReturn(confirmExpected);

        ResponseEntity<?> confirmResp = agentController.confirm(
                1L,
                Map.of("actionId", "abc123", "decision", "confirm"));
        assertEquals(HttpStatus.OK, confirmResp.getStatusCode());
        assertEquals(confirmExpected, confirmResp.getBody());
    }
}
