package com.cvinsight.dtos.admin;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class AdminUserResponse {
    private Long id;
    private String name;
    private String email;
    private String role;
    private String status;
    private String companyName;
    private String companyWebsite;
    private String companyRegistrationNumber;
    private String companyRejectionReason;
    /** Only set on create — temporary login password when one was generated. */
    private String temporaryPassword;
}
