package com.example.eventmanagement.service;

import com.example.eventmanagement.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Proxies AI Event Assistant requests and PDF document management to the Python FastAPI RAG service.
 */
@Service
public class ChatbotService {

    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;
    private final String ragServiceUrl;

    public ChatbotService(
            @Value("${rag.service.url:http://localhost:8000}") String ragServiceUrl,
            UserRepository userRepository,
            ObjectMapper objectMapper) {
        this.ragServiceUrl = ragServiceUrl.endsWith("/")
                ? ragServiceUrl.substring(0, ragServiceUrl.length() - 1)
                : ragServiceUrl;
        this.userRepository = userRepository;
        this.objectMapper = objectMapper;
    }

    private void verifyAuthorizedUser(Long userId) {
        if (userId == null || !userRepository.existsById(userId)) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Only logged-in users can manage event assistant documents");
        }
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
        return "RAG service error (" + statusCode + ")";
    }

    private ResponseStatusException unavailableException() {
        return new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "AI Event Assistant service is unavailable at " + ragServiceUrl
                        + ". Please ensure the Python RAG service is running.");
    }

    private Object executeHttp(
            String path,
            String method,
            String contentType,
            byte[] bodyBytes,
            int readTimeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) URI.create(ragServiceUrl + path).toURL().openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(readTimeoutMs);
            conn.setRequestProperty("Accept", "application/json");

            if (contentType != null) {
                conn.setRequestProperty("Content-Type", contentType);
            }

            if (bodyBytes != null) {
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(bodyBytes.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bodyBytes);
                    os.flush();
                }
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
            throw unavailableException();
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    public Object askQuestion(String question, List<Map<String, String>> history) {
        if (question == null || question.trim().isEmpty()) {
            throw new IllegalArgumentException("Please enter a question for the AI Event Assistant");
        }

        Map<String, Object> payload = Map.of(
                "question", question.trim(),
                "history", history != null ? history : List.of()
        );

        byte[] jsonBytes = objectMapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8);
        return executeHttp("/ask", "POST", "application/json", jsonBytes, 120000);
    }

    public Object uploadDocument(MultipartFile file, Long userId) {
        verifyAuthorizedUser(userId);

        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Please select a PDF file to upload");
        }

        String originalName = file.getOriginalFilename();
        if (originalName == null || !originalName.toLowerCase().endsWith(".pdf")) {
            throw new IllegalArgumentException("Only PDF (.pdf) documents are supported");
        }

        String safeFilename = originalName.replace("\"", "").replace("\\", "/");
        int slashIdx = safeFilename.lastIndexOf('/');
        if (slashIdx >= 0) {
            safeFilename = safeFilename.substring(slashIdx + 1);
        }

        try {
            String boundary = "----EventMgmtBoundary" + UUID.randomUUID().toString().replace("-", "");
            ByteArrayOutputStream payloadStream = new ByteArrayOutputStream();
            String headerPart = "--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"file\"; filename=\"" + safeFilename + "\"\r\n"
                    + "Content-Type: application/pdf\r\n\r\n";
            payloadStream.write(headerPart.getBytes(StandardCharsets.UTF_8));
            payloadStream.write(file.getBytes());
            payloadStream.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

            return executeHttp(
                    "/documents/upload",
                    "POST",
                    "multipart/form-data; boundary=" + boundary,
                    payloadStream.toByteArray(),
                    120000);
        } catch (IOException ex) {
            throw new IllegalArgumentException("Failed to read uploaded PDF file");
        }
    }

    public Object listDocuments() {
        return executeHttp("/documents", "GET", null, null, 30000);
    }

    public Object deleteDocument(String filename, Long userId) {
        verifyAuthorizedUser(userId);

        if (filename == null || filename.trim().isEmpty()) {
            throw new IllegalArgumentException("Document filename is required");
        }

        String encoded = URLEncoder.encode(filename.trim(), StandardCharsets.UTF_8).replace("+", "%20");
        return executeHttp("/documents/" + encoded, "DELETE", null, null, 30000);
    }
}
