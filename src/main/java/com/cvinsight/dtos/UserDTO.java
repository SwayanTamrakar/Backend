package com.cvinsight.dtos;


import com.cvinsight.entities.enums.AuthProvider;
import com.cvinsight.entities.enums.Role;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor

public class UserDTO {
    private Long id;
    private String username;
    private String email;
    private String password;
    private String contact;
    private String address;
    private Role role;
    private AuthProvider authProvider;
}