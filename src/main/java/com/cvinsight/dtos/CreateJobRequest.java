package com.cvinsight.dtos;

import lombok.Data;

@Data
public class CreateJobRequest {
    private String title;
    private String company;
    private String location;
    private Object skills;
    private String qualifications;
}
