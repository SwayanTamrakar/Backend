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
    /** Only set on create — temporary login password when one was generated. */
    private String temporaryPassword;
}
