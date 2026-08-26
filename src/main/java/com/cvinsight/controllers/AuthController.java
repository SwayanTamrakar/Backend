package com.cvinsight.controllers;

import com.cvinsight.dtos.*;
import com.cvinsight.entities.User;
import com.cvinsight.entities.enums.AuthProvider;
import com.cvinsight.mapper.UserMapper;
import com.cvinsight.respositories.UserRepository;
import com.cvinsight.security.PasswordPolicy;
import com.cvinsight.services.SessionService;
import com.cvinsight.services.impl.AuthService;
import com.cvinsight.config.GoogleOAuthProperties;
import com.cvinsight.config.MailProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.apache.coyote.BadRequestException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/auth")
@CrossOrigin(origins = "http://localhost:5173")
@RequiredArgsConstructor
public class AuthController {
    private final AuthService authService;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final SessionService sessionService;
    private final GoogleOAuthProperties googleOAuthProperties;
    private final MailProperties mailProperties;

    @GetMapping("/google/enabled")
    public ResponseEntity<Map<String, Boolean>> googleEnabled() {
        return ResponseEntity.ok(Map.of("enabled", googleOAuthProperties.isConfigured()));
    }

    @GetMapping("/otp/enabled")
    public ResponseEntity<Map<String, Boolean>> otpEnabled() {
        return ResponseEntity.ok(Map.of("enabled", mailProperties.isConfigured()));
    }

    @PostMapping("/register")
    public ResponseEntity<RegisterResponse> register(@RequestBody RegisterRequest request) throws BadRequestException {
        return ResponseEntity.ok(authService.register(request));
    }

    @PostMapping("/login")
    public AuthResponse login(@RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        AuthResponse response = authService.login(request);
        User user = userRepository.findByEmail(response.getUserDTO().getEmail()).orElseThrow();
        sessionService.createSession(user, response.getToken(), httpRequest);
        return response;
    }

    @GetMapping("/me")
    public ResponseEntity<UserDTO> getCurrentUser(Authentication authentication) {
        String email = authentication.getName();
        User user = userRepository.findByEmail(email).orElseThrow();
        return ResponseEntity.ok(UserMapper.toDTO(user));
    }

    @PostMapping("/verify")
    public ResponseEntity<AuthResponse> verify(
            @RequestBody VerifyDTO request,
            HttpServletRequest httpRequest
    ) throws BadRequestException {
        AuthResponse response = authService.verify(request);
        User user = userRepository.findByEmail(response.getUserDTO().getEmail()).orElseThrow();
        sessionService.createSession(user, response.getToken(), httpRequest);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/resend-otp")
    public ResponseEntity<ResendOtpResponse> resendOtp(@RequestBody ResendDTO request) throws BadRequestException {
        return ResponseEntity.ok(authService.resendOtp(request));
    }

    @PostMapping("/logout")
    public ResponseEntity<String> logout(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            sessionService.revokeByToken(header.substring(7));
        }
        return ResponseEntity.ok("Logged out.");
    }

    @GetMapping("/sessions")
    public ResponseEntity<List<SessionResponse>> mySessions(
            Authentication authentication,
            HttpServletRequest request
    ) {
        String token = bearer(request);
        return ResponseEntity.ok(sessionService.listMine(authentication.getName(), token));
    }

    @DeleteMapping("/sessions/{id}")
    public ResponseEntity<Void> revokeMySession(
            Authentication authentication,
            @PathVariable Long id
    ) {
        sessionService.revoke(id, authentication.getName(), false);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/sessions/revoke-others")
    public ResponseEntity<String> revokeOthers(
            Authentication authentication,
            HttpServletRequest request
    ) {
        sessionService.revokeOthers(authentication.getName(), bearer(request));
        return ResponseEntity.ok("Other sessions revoked.");
    }

    @PostMapping("/change-password")
    public ResponseEntity<String> changePassword(
            Authentication authentication,
            @Valid @RequestBody ChangePasswordRequest request
    ) throws BadRequestException {
        User user = userRepository.findByEmail(authentication.getName()).orElseThrow();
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

    private String bearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            return header.substring(7);
        }
        return null;
    }
}
