package com.example.eventmanagement.repository;

import com.example.eventmanagement.entity.Registration;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RegistrationRepository extends JpaRepository<Registration, Long> {

    List<Registration> findByUserIdOrderByIdDesc(Long userId);

    List<Registration> findByEventIdAndStatus(Long eventId, String status);

    boolean existsByUserIdAndEventIdAndStatus(Long userId, Long eventId, String status);

    long countByEventIdAndStatus(Long eventId, String status);

    void deleteByEventId(Long eventId);
}
