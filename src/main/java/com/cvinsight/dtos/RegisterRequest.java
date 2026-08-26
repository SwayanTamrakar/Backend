package com.cvinsight.dtos;

import com.cvinsight.entities.enums.AuthProvider;
import com.cvinsight.entities.enums.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class RegisterRequest {

    @Email
    private String email;

    @NotBlank
    private String password;

    private String username;

    /** Required when registering as Recruiter. */
    private String companyName;

    /** Optional supporting details for admin company verification. */
    private String companyWebsite;

    private String companyRegistrationNumber;

    private Role role;

    private AuthProvider authProvider;
}
