package com.cvinsight.config;

import com.cvinsight.entities.User;
import com.cvinsight.entities.enums.AuthProvider;
import com.cvinsight.entities.enums.Role;
import com.cvinsight.respositories.PendingRegistrationRepository;
import com.cvinsight.respositories.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Ensures local Figma/demo capture accounts exist with a known password.
 */
@Slf4j
@Component
@Order(2)
@RequiredArgsConstructor
public class CaptureAccountSeeder implements ApplicationRunner {

    private static final String PASSWORD = "Capture123!";

    private final UserRepository userRepository;
    private final PendingRegistrationRepository pendingRegistrationRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    public void run(ApplicationArguments args) {
        seed("capture.candidate@cvinsight.local", "capture candidate", Role.CANDIDATE);
        seed("capture.recruiter@cvinsight.local", "capture recruiter", Role.RECRUITER);
        seed("capture.admin@cvinsight.local", "capture admin", Role.ADMIN);
    }

    private void seed(String email, String username, Role role) {
        try {
            pendingRegistrationRepository.deleteByEmail(email);
        } catch (Exception ignored) {
            // table may not exist yet on first boot
        }

        User user = userRepository.findByEmail(email).orElseGet(User::new);
        boolean created = user.getId() == null;
        user.setEmail(email);
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode(PASSWORD));
        user.setRole(role);
        user.setAuthProvider(AuthProvider.LOCAL);
        user.setStatus("Active");
        userRepository.save(user);
        log.info("{} capture account {} ({})", created ? "Created" : "Reset", email, role.getLabel());
    }
}
