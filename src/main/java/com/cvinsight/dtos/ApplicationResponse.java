package com.cvinsight.dtos;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class ApplicationResponse {
    private Long id;
    private Long jobId;
    private String candidateName;
    private String candidateEmail;
    private String resumeName;
    private int score;
    private String status;
    private List<String> flags;
    private String aiSummary;
    private String appliedAt;
}
