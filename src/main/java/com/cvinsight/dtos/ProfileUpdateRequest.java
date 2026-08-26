package com.cvinsight.dtos;

import lombok.Data;

@Data
public class ProfileUpdateRequest {
    private String username;
    private String companyName;
    private String contact;
    private String address;
}
