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

    /** NPR — Pro monthly subscription. */
    @Builder.Default
    private Integer proMonthlyPrice = 3499;

    /** NPR — Pro yearly subscription. */
    @Builder.Default
    private Integer proYearlyPrice = 34990;

    /** NPR — Enterprise monthly subscription. */
    @Builder.Default
    private Integer enterpriseMonthlyPrice = 9999;

    /** NPR — Enterprise yearly subscription. */
    @Builder.Default
    private Integer enterpriseYearlyPrice = 99990;
}
