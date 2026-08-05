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
@Table(name = "chat_message")
public class ChatMessage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long conversationId;

    private String senderEmail;
    private String senderName;
    private String senderRole;

    @Column(length = 4000)
    private String body;

    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
