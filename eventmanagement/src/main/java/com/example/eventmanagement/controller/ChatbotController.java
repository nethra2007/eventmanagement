package com.example.eventmanagement.controller;

import com.example.eventmanagement.service.ChatbotService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/chat")
public class ChatbotController {

    private final ChatbotService chatbotService;

    public ChatbotController(ChatbotService chatbotService) {
        this.chatbotService = chatbotService;
    }

    @PostMapping("/ask")
    @SuppressWarnings("unchecked")
    public ResponseEntity<?> askQuestion(@RequestBody Map<String, Object> request) {
        try {
            String question = request != null && request.get("question") != null
                    ? request.get("question").toString()
                    : "";
            List<Map<String, String>> history = null;
            if (request != null && request.get("history") instanceof List<?> rawList) {
                history = (List<Map<String, String>>) rawList;
            }
            return ResponseEntity.ok(chatbotService.askQuestion(question, history));
        } catch (ResponseStatusException ex) {
            return ResponseEntity.status(ex.getStatusCode())
                    .body(Map.of("message", ex.getReason() != null ? ex.getReason() : "RAG service error"));
        }
    }

    @PostMapping("/documents")
    public ResponseEntity<?> uploadDocument(
            @RequestParam("file") MultipartFile file,
            @RequestHeader(value = "X-User-Id", required = false) Long headerUserId,
            @RequestParam(value = "userId", required = false) Long paramUserId) {
        try {
            Long userId = headerUserId != null ? headerUserId : paramUserId;
            return ResponseEntity.ok(chatbotService.uploadDocument(file, userId));
        } catch (ResponseStatusException ex) {
            return ResponseEntity.status(ex.getStatusCode())
                    .body(Map.of("message", ex.getReason() != null ? ex.getReason() : "Upload failed"));
        }
    }

    @GetMapping("/documents")
    public ResponseEntity<?> listDocuments() {
        try {
            return ResponseEntity.ok(chatbotService.listDocuments());
        } catch (ResponseStatusException ex) {
            return ResponseEntity.status(ex.getStatusCode())
                    .body(Map.of("message", ex.getReason() != null ? ex.getReason() : "Unable to list documents"));
        }
    }

    @DeleteMapping("/documents/{filename}")
    public ResponseEntity<?> deleteDocument(
            @PathVariable String filename,
            @RequestHeader(value = "X-User-Id", required = false) Long headerUserId,
            @RequestParam(value = "userId", required = false) Long paramUserId) {
        try {
            Long userId = headerUserId != null ? headerUserId : paramUserId;
            return ResponseEntity.ok(chatbotService.deleteDocument(filename, userId));
        } catch (ResponseStatusException ex) {
            return ResponseEntity.status(ex.getStatusCode())
                    .body(Map.of("message", ex.getReason() != null ? ex.getReason() : "Unable to delete document"));
        }
    }
}
