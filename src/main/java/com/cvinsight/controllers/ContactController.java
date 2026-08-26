package com.cvinsight.controllers;

import com.cvinsight.dtos.ContactRequest;
import com.cvinsight.services.EmailService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/contact")
@CrossOrigin(origins = "http://localhost:5173")
@RequiredArgsConstructor
public class ContactController {

    private final EmailService emailService;

    @PostMapping
    public ResponseEntity<Map<String, Object>> submit(@RequestBody ContactRequest request) {
        if (request.getName() == null || request.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name is required.");
        }
        if (request.getEmail() == null || request.getEmail().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email is required.");
        }
        if (request.getMessage() == null || request.getMessage().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message is required.");
        }

        boolean sent = emailService.sendContactMessage(
                request.getName().trim(),
                request.getEmail().trim(),
                request.getMessage().trim()
        );
        if (!sent) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Website email is not configured. Set Gmail username/password (app password) in application-local.properties, then restart the backend."
            );
        }
        return ResponseEntity.ok(Map.of(
                "ok", true,
                "message", "Message sent from the website to swayantamrakar612@gmail.com."
        ));
    }
}
