package com.example.eventmanagement.service;

import com.example.eventmanagement.entity.User;
import com.example.eventmanagement.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Proxies AI Event Agent requests to the Python RAG/Agent service with verified user identity.
 */
@Service
public class AgentService {

    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;
    private final String ragServiceUrl;

    public AgentService(
            @Value("${rag.service.url:http://localhost:8000}") String ragServiceUrl,
            UserRepository userRepository,
            ObjectMapper objectMapper) {
        this.ragServiceUrl = ragServiceUrl.endsWith("/")
                ? ragServiceUrl.substring(0, ragServiceUrl.length() - 1)
                : ragServiceUrl;
        this.userRepository = userRepository;
        this.objectMapper = objectMapper;
    }

    private User requireVerifiedUser(Long userId) {
        if (userId == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Please sign in to use the AI Event Agent");
        }
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Authenticated user account not found"));
    }

    private String extractErrorMessage(int statusCode, String body) {
        if (body != null && !body.isBlank()) {
            try {
                JsonNode node = objectMapper.readTree(body);
                if (node.hasNonNull("detail")) {
                    JsonNode detail = node.get("detail");
                    return detail.isString() ? detail.asString() : detail.toString();
                }
                if (node.hasNonNull("message")) {
                    JsonNode msg = node.get("message");
                    return msg.isString() ? msg.asString() : msg.toString();
                }
            } catch (Exception ignored) {
                // Fall back to generic message if response is not JSON
            }
        }
        return "AI Event Agent service error (" + statusCode + ")";
    }

    private Object postToAgentService(String path, Map<String, Object> payload) {
        HttpURLConnection conn = null;
        try {
            byte[] jsonBytes = objectMapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8);
            conn = (HttpURLConnection) URI.create(ragServiceUrl + path).toURL().openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(120000);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(jsonBytes.length);

            try (OutputStream os = conn.getOutputStream()) {
                os.write(jsonBytes);
                os.flush();
            }

            int statusCode = conn.getResponseCode();
            InputStream stream = statusCode >= 200 && statusCode < 300
                    ? conn.getInputStream()
                    : conn.getErrorStream();

            String responseBody = "";
            if (stream != null) {
                try (InputStream is = stream) {
                    responseBody = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                }
            }

            if (statusCode >= 200 && statusCode < 300) {
                return objectMapper.readValue(responseBody, Object.class);
            }
            throw new ResponseStatusException(
                    HttpStatus.valueOf(statusCode),
                    extractErrorMessage(statusCode, responseBody));
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "AI Event Agent service is unavailable at " + ragServiceUrl
                            + ". Please ensure the Python RAG/Agent service is running.");
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    public Object chat(
            Long userId,
            String message,
            List<Map<String, String>> history,
            String pendingActionId) {
        User user = requireVerifiedUser(userId);

        if (message == null || message.trim().isEmpty()) {
            throw new IllegalArgumentException("Please enter a message for the AI Event Agent");
        }

        Map<String, Object> payload = new HashMap<>();
        payload.put("message", message.trim());
        payload.put("userId", user.getId());
        payload.put("userName", user.getName() != null ? user.getName() : "");
        payload.put("userEmail", user.getEmail() != null ? user.getEmail() : "");
        payload.put("history", history != null ? history : List.of());
        if (pendingActionId != null && !pendingActionId.isBlank()) {
            payload.put("pendingActionId", pendingActionId.trim());
        }

        return postToAgentService("/agent/chat", payload);
    }

    public Object confirm(Long userId, String actionId, String decision) {
        User user = requireVerifiedUser(userId);

        if (actionId == null || actionId.trim().isEmpty()) {
            throw new IllegalArgumentException("Action ID is required");
        }
        if (decision == null || decision.trim().isEmpty()) {
            throw new IllegalArgumentException("Confirmation decision is required");
        }

        Map<String, Object> payload = Map.of(
                "actionId", actionId.trim(),
                "decision", decision.trim(),
                "userId", user.getId()
        );

        return postToAgentService("/agent/confirm", payload);
    }
}
