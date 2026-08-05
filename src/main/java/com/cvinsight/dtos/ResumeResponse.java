package com.cvinsight.dtos;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class ResumeResponse {
    private Long id;
    private String fileName;
    private String candidateEmail;
    private String candidateName;
    private String uploadedAt;
    private boolean hasFile;
    private boolean primaryResume;
}
