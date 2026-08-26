package com.cvinsight.services;

import com.cvinsight.config.MailProperties;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {
    private final JavaMailSender mailSender;
    private final MailProperties mailProperties;

    @Value("${contact.inbox:swayantamrakar612@gmail.com}")
    private String contactInbox;

    @Value("${spring.mail.username:}")
    private String mailFrom;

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
            if (mailFrom != null && !mailFrom.isBlank()) {
                message.setFrom(mailFrom);
            }
            mailSender.send(message);
            return true;
        } catch (Exception ex) {
            log.warn("Could not send OTP email to {}: {} — OTP for local testing: {}",
                    email, ex.getMessage(), otp);
            return false;
        }
    }

    /**
     * Sends a contact-form message from the CV Insight website to the project inbox.
     */
    public boolean sendContactMessage(String name, String replyEmail, String body) {
        if (!mailProperties.isConfigured()) {
            log.warn("Contact form blocked: spring.mail.username / password are not configured.");
            return false;
        }
        try {
            MimeMessage mime = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mime, false, "UTF-8");
            helper.setTo(contactInbox);
            helper.setReplyTo(replyEmail);
            helper.setSubject("[CV Insight Website] Message from " + name);
            helper.setText(
                    "This message was submitted from the CV Insight website contact form.\n\n"
                            + "Name: " + name + "\n"
                            + "Visitor email: " + replyEmail + "\n"
                            + "Sent to: " + contactInbox + "\n\n"
                            + "Message:\n"
                            + body
                            + "\n",
                    false
            );
            if (mailFrom != null && !mailFrom.isBlank() && !mailFrom.contains("unused")) {
                helper.setFrom(new InternetAddress(mailFrom, "CV Insight Website"));
            }
            mailSender.send(mime);
            return true;
        } catch (Exception ex) {
            log.warn("Could not send website contact email from {} <{}>: {}", name, replyEmail, ex.getMessage());
            return false;
        }
    }
}
