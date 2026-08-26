package com.cvinsight.dtos;

import com.cvinsight.entities.enums.AuthProvider;
import com.cvinsight.entities.enums.Role;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class UserDTO {
    private Long id;
    private String username;
    private String companyName;
    private String companyWebsite;
    private String companyRegistrationNumber;
    private String companyRejectionReason;
    private String email;
    private String contact;
    private String address;
    private String profileImage;
    private String status;
    private String subscriptionPlan;
    private Role role;
    private AuthProvider authProvider;
}
