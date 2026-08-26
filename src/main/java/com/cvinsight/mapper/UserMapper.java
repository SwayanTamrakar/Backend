package com.cvinsight.mapper;

import com.cvinsight.dtos.UserDTO;
import com.cvinsight.entities.User;
import com.cvinsight.entities.enums.Role;

public class UserMapper {

    public static UserDTO toDTO(User user) {
        if (user == null) {
            return null;
        }
        return UserDTO.builder()
                .id(user.getId())
                .username(user.getUsername())
                .companyName(user.getCompanyName())
                .companyWebsite(user.getCompanyWebsite())
                .companyRegistrationNumber(user.getCompanyRegistrationNumber())
                .companyRejectionReason(user.getCompanyRejectionReason())
                .email(user.getEmail())
                .contact(user.getContact())
                .address(user.getAddress())
                .profileImage(user.getProfileImage())
                .status(user.getStatus() == null ? "Active" : user.getStatus())
                .subscriptionPlan(user.getSubscriptionPlan())
                .role(user.getRole() == null ? Role.CANDIDATE : user.getRole())
                .authProvider(user.getAuthProvider())
                .build();
    }

    public static User toEntity(UserDTO dto) {
        if (dto == null) {
            return null;
        }
        return User.builder()
                .id(dto.getId())
                .username(dto.getUsername())
                .companyName(dto.getCompanyName())
                .companyWebsite(dto.getCompanyWebsite())
                .companyRegistrationNumber(dto.getCompanyRegistrationNumber())
                .companyRejectionReason(dto.getCompanyRejectionReason())
                .email(dto.getEmail())
                .contact(dto.getContact())
                .address(dto.getAddress())
                .profileImage(dto.getProfileImage())
                .status(dto.getStatus() == null ? "Active" : dto.getStatus())
                .subscriptionPlan(dto.getSubscriptionPlan())
                .role(dto.getRole() == null ? Role.CANDIDATE : dto.getRole())
                .authProvider(dto.getAuthProvider())
                .build();
    }
}
