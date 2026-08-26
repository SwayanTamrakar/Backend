package com.cvinsight.entities;

import com.cvinsight.entities.enums.AuthProvider;
import com.cvinsight.entities.enums.Role;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PendingRegistration {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String username;

    @Column(length = 255)
    private String companyName;

    @Column(length = 512)
    private String companyWebsite;

    @Column(length = 128)
    private String companyRegistrationNumber;

    @Column(unique = true)
    private String email;

    private String password;

    @Enumerated(EnumType.STRING)
    @Column(length = 32)
    private Role role;

    @Enumerated(EnumType.STRING)
    @Column(length = 32)
    private AuthProvider authProvider;

    private String otp;

    private LocalDateTime expiryTime;

    @Builder.Default
    private Integer attempts = 0;

    private LocalDateTime resendAvailableAt;
}