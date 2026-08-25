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
@Table(name = "chat_conversation", uniqueConstraints = {
        @UniqueConstraint(columnNames = {"recruiterEmail", "candidateEmail"})
})
public class ChatConversation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String recruiterEmail;
    private String recruiterName;

    private String candidateEmail;
    private String candidateName;

    @Column(length = 1000)
    private String lastMessage;

    /** Unread messages waiting for the recruiter participant. */
    @Builder.Default
    private int recruiterUnreadCount = 0;

    /** Unread messages waiting for the candidate participant. */
    @Builder.Default
    private int candidateUnreadCount = 0;

    @Builder.Default
    private LocalDateTime updatedAt = LocalDateTime.now();

    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
