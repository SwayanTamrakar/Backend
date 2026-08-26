package com.cvinsight.controllers;

import com.cvinsight.dtos.AvatarRequest;
import com.cvinsight.dtos.ChangePasswordRequest;
import com.cvinsight.dtos.ProfileUpdateRequest;
import com.cvinsight.dtos.UserDTO;
import com.cvinsight.entities.User;
import com.cvinsight.entities.enums.AuthProvider;
import com.cvinsight.exceptions.ResourceNotFoundException;
import com.cvinsight.mapper.UserMapper;
import com.cvinsight.respositories.UserRepository;
import com.cvinsight.security.PasswordPolicy;
import com.cvinsight.services.CloudinaryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.apache.coyote.BadRequestException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/users")
@CrossOrigin(origins = "http://localhost:5173")
@RequiredArgsConstructor
public class ProfileController {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final CloudinaryService cloudinaryService;

    @GetMapping("/me")
    public ResponseEntity<UserDTO> me(Authentication authentication) {
        return ResponseEntity.ok(UserMapper.toDTO(currentUser(authentication)));
    }

    @PatchMapping("/me")
    public ResponseEntity<UserDTO> updateMe(
            Authentication authentication,
            @RequestBody ProfileUpdateRequest request
    ) {
        User user = currentUser(authentication);
        if (request.getUsername() != null) user.setUsername(request.getUsername());
        if (request.getCompanyName() != null) user.setCompanyName(request.getCompanyName());
        if (request.getContact() != null) user.setContact(request.getContact());
        if (request.getAddress() != null) user.setAddress(request.getAddress());
        return ResponseEntity.ok(UserMapper.toDTO(userRepository.save(user)));
    }

    @PostMapping("/me/avatar")
    public ResponseEntity<UserDTO> updateAvatar(
            Authentication authentication,
            @RequestBody AvatarRequest request
    ) {
        User user = currentUser(authentication);
        String image = request.getImage();

        if (image == null || image.isBlank()) {
            cloudinaryService.deleteByPublicId(user.getProfileImagePublicId());
            user.setProfileImage(null);
            user.setProfileImagePublicId(null);
            return ResponseEntity.ok(UserMapper.toDTO(userRepository.save(user)));
        }

        if (!image.startsWith("data:image/")) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Avatar must be an image data URL"
            );
        }

        CloudinaryService.UploadResult uploaded = cloudinaryService.uploadAvatar(
                image,
                user.getId() != null ? user.getId().toString() : user.getEmail()
        );
        user.setProfileImage(uploaded.secureUrl());
        user.setProfileImagePublicId(uploaded.publicId());
        return ResponseEntity.ok(UserMapper.toDTO(userRepository.save(user)));
    }

    @PostMapping("/me/change-password")
    public ResponseEntity<String> changePasswordViaUsers(
            Authentication authentication,
            @Valid @RequestBody ChangePasswordRequest request
    ) throws BadRequestException {
        return changePassword(authentication, request);
    }

    private ResponseEntity<String> changePassword(
            Authentication authentication,
            ChangePasswordRequest request
    ) throws BadRequestException {
        User user = currentUser(authentication);
        if (user.getAuthProvider() != AuthProvider.LOCAL || user.getPassword() == null) {
            throw new BadRequestException("Password change is only available for local accounts.");
        }
        if (!passwordEncoder.matches(request.getCurrentPassword(), user.getPassword())) {
            throw new BadRequestException("Current password is incorrect.");
        }
        PasswordPolicy.validate(request.getNewPassword());
        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);
        return ResponseEntity.ok("Password updated.");
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }
}
