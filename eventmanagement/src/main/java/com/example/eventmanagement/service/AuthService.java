
package com.example.eventmanagement.service;

import com.example.eventmanagement.entity.User;
import com.example.eventmanagement.repository.UserRepository;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private final UserRepository userRepository;

    public AuthService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    // Signup
    public User signup(User user) {
        if (user == null) {
            throw new IllegalArgumentException("User details are required");
        }
        String name = user.getName() != null ? user.getName().trim() : "";
        String email = user.getEmail() != null ? user.getEmail().trim().toLowerCase() : "";
        String password = user.getPassword() != null ? user.getPassword() : "";

        if (name.isEmpty()) {
            throw new IllegalArgumentException("Name is required");
        }
        if (email.isEmpty()) {
            throw new IllegalArgumentException("Email is required");
        }
        if (password.length() < 4) {
            throw new IllegalArgumentException("Password must be at least 4 characters");
        }

        User existingUser = userRepository.findByEmail(email);

        if (existingUser != null) {
            throw new IllegalArgumentException("Email already registered");
        }

        user.setName(name);
        user.setEmail(email);
        return userRepository.save(user);
    }

    // Login
    public User login(String email, String password) {
        String normalizedEmail = email != null ? email.trim().toLowerCase() : "";
        if (normalizedEmail.isEmpty() || password == null || password.isEmpty()) {
            throw new IllegalArgumentException("Email and password are required");
        }

        User user = userRepository.findByEmail(normalizedEmail);

        if (user == null) {
            throw new IllegalArgumentException("Email not found");
        }

        if (user.getPassword() == null || !user.getPassword().equals(password)) {
            throw new IllegalArgumentException("Incorrect password");
        }

        return user;
    }
}
