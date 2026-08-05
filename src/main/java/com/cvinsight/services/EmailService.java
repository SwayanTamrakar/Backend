package com.cvinsight.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {
    private final JavaMailSender mailSender;

    /**
     * @return true if the email was sent, false if mail is misconfigured / failed
     */
    public boolean sendOtp(String email, String otp) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setTo(email);
            message.setSubject("User Verification Code");
            message.setText(
                    "Your verification code is: "
                            + otp
                            + "\n\nExpires in 5 minutes."
            );
            mailSender.send(message);
            return true;
        } catch (Exception ex) {
            log.warn("Could not send OTP email to {}: {} — OTP for local testing: {}",
                    email, ex.getMessage(), otp);
            return false;
        }
    }
}
