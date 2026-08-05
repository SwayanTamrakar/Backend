package com.cvinsight.services.impl;

import com.cvinsight.dtos.*;
import com.cvinsight.entities.PendingRegistration;
import com.cvinsight.entities.User;
import com.cvinsight.entities.enums.AuthProvider;
import com.cvinsight.entities.enums.Role;
import com.cvinsight.exceptions.ResourceNotFoundException;
import com.cvinsight.mapper.UserMapper;
import com.cvinsight.respositories.PendingRegistrationRepository;
import com.cvinsight.respositories.UserRepository;
import com.cvinsight.security.JwtService;
import com.cvinsight.security.OtpService;
import com.cvinsight.services.EmailService;
import lombok.RequiredArgsConstructor;
import org.apache.coyote.BadRequestException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;

    private final PendingRegistrationRepository pendingRepository;
    private final OtpService otpService;
    private final EmailService emailService;

    // Registration — always persists pending (and users when email is unavailable)
    public RegisterResponse register(RegisterRequest request) throws BadRequestException {
        if (request.getEmail() == null || request.getEmail().isBlank()) {
            throw new BadRequestException("Email is required.");
        }
        if (request.getPassword() == null || request.getPassword().isBlank()) {
            throw new BadRequestException("Password is required.");
        }

        String email = request.getEmail().trim().toLowerCase();

        if (repository.findByEmail(email).isPresent()) {
            throw new BadRequestException("Email already exists.");
        }

        pendingRepository.deleteByEmail(email);

        String otp = otpService.generateOtp();
        Role role = request.getRole() == null ? Role.CANDIDATE : request.getRole();
        String username = request.getUsername() == null || request.getUsername().isBlank()
                ? email
                : request.getUsername().trim();

        PendingRegistration pending = PendingRegistration.builder()
                .username(username)
                .email(email)
                .password(passwordEncoder.encode(request.getPassword()))
                .role(role)
                .authProvider(AuthProvider.LOCAL)
                .otp(otp)
                .expiryTime(LocalDateTime.now().plusMinutes(5))
                .attempts(0)
                .resendAvailableAt(LocalDateTime.now().plusSeconds(60))
                .build();

        pendingRepository.save(pending);

        boolean emailSent = emailService.sendOtp(email, otp);

        if (emailSent) {
            return RegisterResponse.builder()
                    .message("OTP sent successfully. Check your email.")
                    .requiresOtp(true)
                    .build();
        }

        // Mail is not configured (common in local/dev) — still create the account in `users`
        // so registration never fails with a 500 server error.
        User user = User.builder()
                .username(pending.getUsername())
                .email(pending.getEmail())
                .password(pending.getPassword())
                .role(pending.getRole() == null ? Role.CANDIDATE : pending.getRole())
                .authProvider(AuthProvider.LOCAL)
                .status("Active")
                .build();
        repository.save(user);
        pendingRepository.delete(pending);

        return RegisterResponse.builder()
                .message("Account created and saved to the database. You can sign in now.")
                .requiresOtp(false)
                .build();
    }

    public AuthResponse verify(VerifyDTO request) throws BadRequestException {
        String email = request.getEmail() == null ? "" : request.getEmail().trim().toLowerCase();

        PendingRegistration pending = pendingRepository.findByEmail(email)
                .orElseThrow(() -> new BadRequestException("OTP not found."));

        if (pending.getExpiryTime()
                .isBefore(
                        LocalDateTime.now()
                )) {
            throw new BadRequestException(
                    "OTP expired."
            );
        }

        if (pending.getAttempts() >= 5) {

            pendingRepository.delete(
                    pending
            );

            throw new BadRequestException(
                    "Maximum verification attempts exceeded. Please register again."
            );
        }

        if (!pending.getOtp()
                .equals(request.getOtp())) {

            pending.setAttempts(
                    pending.getAttempts() + 1
            );

            pendingRepository.save(
                    pending
            );

            throw new BadRequestException(
                    "Invalid OTP. Remaining attempts: "
                            + (5 - pending.getAttempts())
            );
        }

        User user =
                User.builder()
                        .username(pending.getUsername())
                        .email(pending.getEmail())
                        .password(pending.getPassword())
                        .role(pending.getRole() == null ? Role.CANDIDATE : pending.getRole())
                        .authProvider(AuthProvider.LOCAL)
                        .status("Active")
                        .build();

        repository.save(user);

        pendingRepository.delete(pending);

        String token = jwtService.generateToken(user);

        return AuthResponse.builder()
                .token(token)
                .userDTO(UserMapper.toDTO(user))
                .build();
    }

    public String resendOtp(
            ResendDTO request
    ) throws BadRequestException {

        PendingRegistration pending =
                pendingRepository
                        .findByEmail(
                                request.getEmail()
                        )
                        .orElseThrow(() ->
                                new BadRequestException(
                                        "Registration not found."
                                )
                        );

        if (pending.getResendAvailableAt()
                .isAfter(LocalDateTime.now())) {

            long secondsRemaining =
                    Duration.between(
                            LocalDateTime.now(),
                            pending.getResendAvailableAt()
                    ).getSeconds();

            throw new BadRequestException(
                    "Please wait "
                            + secondsRemaining
                            + " seconds before requesting another OTP."
            );
        }

        String otp =
                otpService.generateOtp();

        pending.setOtp(otp);

        pending.setAttempts(0);

        pending.setExpiryTime(
                LocalDateTime.now()
                        .plusMinutes(5)
        );

        pending.setResendAvailableAt(
                LocalDateTime.now()
                        .plusSeconds(60)
        );

        pendingRepository.save(pending);

        boolean sent = emailService.sendOtp(pending.getEmail(), otp);
        if (!sent) {
            return "Email could not be sent. Use this OTP: " + otp;
        }
        return "OTP resent successfully.";
    }

    public AuthResponse login(LoginRequest request) {

        String email = request.getEmail() == null ? "" : request.getEmail().trim().toLowerCase();

        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(
                        email,
                        request.getPassword()
                )
        );

        User user = repository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User with given email not found:" + email));

        String token = jwtService.generateToken(user);

        return AuthResponse.builder()
                .token(token)
                .userDTO(UserMapper.toDTO(user))
                .build();
    }
}
