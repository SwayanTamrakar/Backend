package com.cvinsight.dtos.admin;

import lombok.Data;

@Data
public class CreateAdminUserRequest {
    private String name;
    private String email;
    private String role;
    /** Optional. If blank, a default temporary password is used. */
    private String password;
}
