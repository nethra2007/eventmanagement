package com.example.eventmanagement.controller;

import com.example.eventmanagement.entity.User;
import com.example.eventmanagement.service.AgentService;
import com.example.eventmanagement.service.AuthTokenService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/agent")
public class AgentController {

    private final AgentService agentService;
    private final AuthTokenService authTokenService;

    public AgentController(AgentService agentService, AuthTokenService authTokenService) {
        this.agentService = agentService;
        this.authTokenService = authTokenService;
    }

    @PostMapping("/chat")
    @SuppressWarnings("unchecked")
    public ResponseEntity<?> chat(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody Map<String, Object> request) {
        User currentUser = authTokenService.requireAuthenticatedUser(authorization);
        try {
            String message = request != null && request.get("message") != null
                    ? request.get("message").toString()
                    : "";
            String pendingActionId = request != null && request.get("pendingActionId") != null
                    ? request.get("pendingActionId").toString()
                    : null;
            List<Map<String, String>> history = null;
            if (request != null && request.get("history") instanceof List<?> rawList) {
                history = (List<Map<String, String>>) rawList;
            }
            return ResponseEntity.ok(
                    agentService.chat(currentUser, authorization, message, history, pendingActionId));
        } catch (ResponseStatusException ex) {
            return ResponseEntity.status(ex.getStatusCode())
                    .body(Map.of("message", ex.getReason() != null ? ex.getReason() : "AI Event Agent error"));
        }
    }

    @PostMapping("/confirm")
    public ResponseEntity<?> confirm(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody Map<String, Object> request) {
        User currentUser = authTokenService.requireAuthenticatedUser(authorization);
        try {
            String actionId = request != null && request.get("actionId") != null
                    ? request.get("actionId").toString()
                    : "";
            String decision = request != null && request.get("decision") != null
                    ? request.get("decision").toString()
                    : "";
            return ResponseEntity.ok(
                    agentService.confirm(currentUser, authorization, actionId, decision));
        } catch (ResponseStatusException ex) {
            return ResponseEntity.status(ex.getStatusCode())
                    .body(Map.of("message", ex.getReason() != null ? ex.getReason() : "Confirmation failed"));
        }
    }
}
