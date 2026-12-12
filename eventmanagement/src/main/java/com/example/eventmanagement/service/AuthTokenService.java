package com.example.eventmanagement.service;

import com.example.eventmanagement.entity.User;
import com.example.eventmanagement.exception.UnauthorizedException;
import com.example.eventmanagement.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;

/**
 * Issues and verifies HMAC-SHA256 authentication tokens so backend endpoints
 * never blindly trust a client-supplied user ID.
 */
@Service
public class AuthTokenService {

    private static final long TOKEN_TTL_SECONDS = 7L * 24L * 60L * 60L; // 7 days

    private final byte[] secretBytes;
    private final UserRepository userRepository;

    public AuthTokenService(
            @Value("${auth.token.secret:eventmanagement-local-dev-signing-key-change-in-prod}") String secret,
            UserRepository userRepository) {
        this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        this.userRepository = userRepository;
    }

    public String generateToken(User user) {
        if (user == null || user.getId() == null) {
            throw new IllegalArgumentException("Cannot issue token for unsaved user");
        }
        long issuedAt = Instant.now().getEpochSecond();
        String payload = user.getId() + ":" + issuedAt;
        String sig = sign(payload);
        String raw = payload + ":" + sig;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public User requireAuthenticatedUser(String authorizationHeader) {
        if (authorizationHeader == null || authorizationHeader.isBlank()) {
            throw new UnauthorizedException("Authentication required. Please sign in.");
        }

        String token = authorizationHeader.trim();
        if (token.regionMatches(true, 0, "Bearer ", 0, 7)) {
            token = token.substring(7).trim();
        }
        if (token.isEmpty()) {
            throw new UnauthorizedException("Authentication token is missing.");
        }

        String decoded;
        try {
            decoded = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            throw new UnauthorizedException("Invalid authentication token.");
        }

        String[] parts = decoded.split(":");
        if (parts.length != 3) {
            throw new UnauthorizedException("Invalid authentication token format.");
        }

        long userId;
        long issuedAt;
        try {
            userId = Long.parseLong(parts[0]);
            issuedAt = Long.parseLong(parts[1]);
        } catch (NumberFormatException ex) {
            throw new UnauthorizedException("Invalid authentication token claims.");
        }

        String expectedSig = sign(parts[0] + ":" + parts[1]);
        if (!MessageDigest.isEqual(
                expectedSig.getBytes(StandardCharsets.UTF_8),
                parts[2].getBytes(StandardCharsets.UTF_8))) {
            throw new UnauthorizedException("Invalid authentication token signature.");
        }

        long now = Instant.now().getEpochSecond();
        if (now - issuedAt > TOKEN_TTL_SECONDS || issuedAt > now + 300) {
            throw new UnauthorizedException("Session expired. Please sign in again.");
        }

        return userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Authenticated user account no longer exists."));
    }

    private String sign(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretBytes, "HmacSHA256"));
            byte[] hmacBytes = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hmacBytes);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign authentication token", ex);
        }
    }
}
