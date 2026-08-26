package com.cvinsight.dtos.admin;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class AdminSettingsResponse {
    private boolean allowSelfRegister;
    private boolean requireEmailVerify;
    private String defaultRole;
    private int maxUploadsPerDay;
    private int proMonthlyPrice;
    private int proYearlyPrice;
    private int enterpriseMonthlyPrice;
    private int enterpriseYearlyPrice;
}
