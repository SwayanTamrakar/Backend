package com.cvinsight.dtos;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class JobResponse {
    private Long id;
    private String title;
    private String company;
    private String location;
    private List<String> skills;
    private String qualifications;
    private String status;
    private String postedBy;
    private String createdAt;
}
