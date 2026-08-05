package com.cvinsight.controllers;

import com.cvinsight.dtos.NotificationResponse;
import com.cvinsight.entities.Notification;
import com.cvinsight.exceptions.ResourceNotFoundException;
import com.cvinsight.respositories.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/notifications")
@CrossOrigin(origins = "http://localhost:5173")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationRepository notificationRepository;

    @GetMapping
    public ResponseEntity<List<NotificationResponse>> list(Authentication authentication) {
        String email = authentication.getName();
        return ResponseEntity.ok(
                notificationRepository.findByRecipientEmailIgnoreCaseOrderByCreatedAtDesc(email).stream()
                        .map(this::toResponse)
                        .collect(Collectors.toList())
        );
    }

    @PatchMapping("/{id}/read")
    public ResponseEntity<NotificationResponse> markRead(
            Authentication authentication,
            @PathVariable Long id
    ) {
        Notification notification = notificationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found"));
        if (!notification.getRecipientEmail().equalsIgnoreCase(authentication.getName())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not your notification");
        }
        notification.setReadFlag(true);
        return ResponseEntity.ok(toResponse(notificationRepository.save(notification)));
    }

    @PostMapping("/read-all")
    public ResponseEntity<List<NotificationResponse>> markAllRead(Authentication authentication) {
        String email = authentication.getName();
        List<Notification> updated = notificationRepository
                .findByRecipientEmailIgnoreCaseOrderByCreatedAtDesc(email)
                .stream()
                .peek(n -> n.setReadFlag(true))
                .map(notificationRepository::save)
                .toList();
        return ResponseEntity.ok(updated.stream().map(this::toResponse).collect(Collectors.toList()));
    }

    private NotificationResponse toResponse(Notification n) {
        return NotificationResponse.builder()
                .id(n.getId())
                .title(n.getTitle())
                .body(n.getBody())
                .time(relativeTime(n.getCreatedAt()))
                .read(n.isReadFlag())
                .build();
    }

    private String relativeTime(LocalDateTime time) {
        if (time == null) return "Just now";
        Duration d = Duration.between(time, LocalDateTime.now());
        long minutes = Math.max(0, d.toMinutes());
        if (minutes < 1) return "Just now";
        if (minutes < 60) return minutes + " min ago";
        long hours = d.toHours();
        if (hours < 24) return hours + " hr ago";
        long days = d.toDays();
        return days + " day" + (days == 1 ? "" : "s") + " ago";
    }
}
