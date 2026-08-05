package com.cvinsight.dtos.admin;

import lombok.Data;

@Data
public class UpdateAdminUserRequest {
    private String name;
    private String role;
    private String status;
}
