package com.cvinsight.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
public class Application {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long jobId;
    private String candidateName;
    private String candidateEmail;
    private String resumeName;

    @Builder.Default
    private int score = 0;

    @Builder.Default
    private String status = "Applied";

    @Column(length = 1000)
    private String flagsCsv;

    @Column(length = 2000)
    private String aiSummary;

    @Column(columnDefinition = "TEXT")
    private String resumeText;

    @Builder.Default
    private LocalDate appliedAt = LocalDate.now();
}
