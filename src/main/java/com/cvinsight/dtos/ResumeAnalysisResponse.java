package com.cvinsight.dtos;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class ResumeAnalysisResponse {
    private Long resumeId;
    private Long jobId;
    private String fileName;
    private String candidateName;
    private String candidateEmail;
    private int score;
    private List<String> flags;
    private String aiSummary;
}
