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
public class Resume {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** One candidate may have many resumes; uniqueness was removed for multi-upload. */
    private String candidateEmail;

    private String candidateName;

    private String fileName;

    @Column(columnDefinition = "TEXT")
    private String extractedText;

    /** Relative filename under uploads/resumes */
    private String storagePath;

    /** Used when applying if no resumeId is provided. */
    @Builder.Default
    private boolean primaryResume = false;

    @Builder.Default
    private LocalDateTime uploadedAt = LocalDateTime.now();
}
