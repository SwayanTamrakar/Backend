package com.cvinsight.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
public class AppSettings {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Builder.Default
    private boolean allowSelfRegister = true;

    @Builder.Default
    private boolean requireEmailVerify = true;

    @Builder.Default
    private String defaultRole = "Candidate";

    @Builder.Default
    private int maxUploadsPerDay = 50;
}
