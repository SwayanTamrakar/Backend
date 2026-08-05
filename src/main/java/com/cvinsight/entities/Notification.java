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
public class Notification {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String recipientEmail;
    private String title;

    @Column(length = 1000)
    private String body;

    @Builder.Default
    private boolean readFlag = false;

    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
