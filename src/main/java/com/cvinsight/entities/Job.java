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
public class Job {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String title;
    private String company;
    private String location;

    @Column(length = 1000)
    private String skillsCsv;

    @Column(length = 2000)
    private String qualifications;

    @Builder.Default
    private String status = "Open";

    private String postedBy;
    private String postedByEmail;

    @Builder.Default
    private LocalDate createdAt = LocalDate.now();
}
