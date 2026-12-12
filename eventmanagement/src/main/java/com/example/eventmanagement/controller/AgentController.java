package com.example.eventmanagement.controller;

import com.example.eventmanagement.service.AgentService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/agent")
public class AgentController {

    private final AgentService agentService;

    public AgentController(AgentService agentService) {
        this.agentService = agentService;
    }

    private Long resolveUserId(Long headerUserId, Map<String, Object> body) {
        if (headerUserId != null) {
            return headerUserId;
        }
        if (body != null && body.get("userId") != null) {
            try {
                return Long.valueOf(body.get("userId").toString());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    @PostMapping("/chat")
    @SuppressWarnings("unchecked")
    public ResponseEntity<?> chat(
            @RequestHeader(value = "X-User-Id", required = false) Long headerUserId,
            @RequestBody Map<String, Object> request) {
        try {
            Long userId = resolveUserId(headerUserId, request);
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
            return ResponseEntity.ok(agentService.chat(userId, message, history, pendingActionId));
        } catch (ResponseStatusException ex) {
            return ResponseEntity.status(ex.getStatusCode())
                    .body(Map.of("message", ex.getReason() != null ? ex.getReason() : "AI Event Agent error"));
        }
    }

    @PostMapping("/confirm")
    public ResponseEntity<?> confirm(
            @RequestHeader(value = "X-User-Id", required = false) Long headerUserId,
            @RequestBody Map<String, Object> request) {
        try {
            Long userId = resolveUserId(headerUserId, request);
            String actionId = request != null && request.get("actionId") != null
                    ? request.get("actionId").toString()
                    : "";
            String decision = request != null && request.get("decision") != null
                    ? request.get("decision").toString()
                    : "";
            return ResponseEntity.ok(agentService.confirm(userId, actionId, decision));
        } catch (ResponseStatusException ex) {
            return ResponseEntity.status(ex.getStatusCode())
                    .body(Map.of("message", ex.getReason() != null ? ex.getReason() : "Confirmation failed"));
        }
    }
}
