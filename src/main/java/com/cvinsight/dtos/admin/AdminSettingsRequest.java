package com.cvinsight.dtos.admin;

import lombok.Data;

@Data
public class AdminSettingsRequest {
    private Boolean allowSelfRegister;
    private Boolean requireEmailVerify;
    private String defaultRole;
    private Integer maxUploadsPerDay;
}
