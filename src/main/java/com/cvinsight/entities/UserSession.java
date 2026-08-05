package com.cvinsight.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
@Table(name = "user_session")
public class UserSession {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String email;

    private String username;

    private String role;

    /** JWT ID (jti) — used to revoke this session */
    @Column(nullable = false, unique = true, length = 64)
    private String tokenJti;

    private String ipAddress;

    @Column(length = 500)
    private String userAgent;

    @Builder.Default
    private boolean active = true;

    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    @Builder.Default
    private LocalDateTime lastSeenAt = LocalDateTime.now();

    private LocalDateTime expiresAt;

    private LocalDateTime revokedAt;
}
