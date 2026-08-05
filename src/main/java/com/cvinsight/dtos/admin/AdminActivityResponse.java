package com.cvinsight.dtos.admin;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class AdminActivityResponse {
    private Long id;
    private String time;
    private String actor;
    private String action;
    private String detail;
}
