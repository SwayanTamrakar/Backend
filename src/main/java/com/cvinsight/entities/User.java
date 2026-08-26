package com.cvinsight.entities;

import com.cvinsight.entities.enums.AuthProvider;
import com.cvinsight.entities.enums.Role;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
@Table(name = "users")
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String username;

    /** Employer / organization name (recruiters). */
    @Column(length = 255)
    private String companyName;

    /** Official company website (recruiters — reviewed by admin). */
    @Column(length = 512)
    private String companyWebsite;

    /** Business / company registration number (optional, reviewed by admin). */
    @Column(length = 128)
    private String companyRegistrationNumber;

    /** Set when admin rejects a company registration. */
    @Column(length = 1000)
    private String companyRejectionReason;

    @Column(unique = true)
    private String email;

    private String password;

    @Column(length = 20)
    private String contact;

    private String address;

    /** Cloudinary secure URL (not base64). */
    @Column(length = 512)
    private String profileImage;

    /** Cloudinary public_id for replace/delete. */
    @Column(length = 255)
    private String profileImagePublicId;

    @Builder.Default
    private String status = "Active";

    private String subscriptionPlan;

    @Enumerated(EnumType.STRING)
    @Column(length = 32)
    private Role role;

    @Enumerated(EnumType.STRING)
    @Column(length = 32)
    private AuthProvider authProvider;
}
