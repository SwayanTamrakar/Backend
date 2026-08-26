package com.cvinsight.controllers;

import com.cvinsight.entities.PaymentRecord;
import com.cvinsight.entities.User;
import com.cvinsight.exceptions.ResourceNotFoundException;
import com.cvinsight.respositories.PaymentRecordRepository;
import com.cvinsight.respositories.UserRepository;
import com.cvinsight.services.EsewaPaymentService;
import com.cvinsight.services.KhaltiPaymentService;
import com.cvinsight.services.PricingConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/payments")
@CrossOrigin(origins = "http://localhost:5173")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentRecordRepository paymentRecordRepository;
    private final UserRepository userRepository;
    private final KhaltiPaymentService khaltiPaymentService;
    private final EsewaPaymentService esewaPaymentService;
    private final PricingConfigService pricingConfigService;

    private static final Set<String> VALID_PLANS = Set.of("pro", "pro-year", "enterprise", "enterprise-year");

    private static final Map<String, String> PLAN_NAMES = Map.of(
            "pro", "Pro (Monthly)",
            "pro-year", "Pro (Yearly)",
            "enterprise", "Enterprise (Monthly)",
            "enterprise-year", "Enterprise (Yearly)"
    );

    @GetMapping("/plans")
    public ResponseEntity<Map<String, Object>> listPlans() {
        return ResponseEntity.ok(pricingConfigService.publicPlansPayload());
    }

    @PostMapping("/khalti/init")
    public ResponseEntity<Map<String, String>> khaltiInit(
            Authentication authentication,
            @RequestBody Map<String, String> body
    ) {
        User user = currentUser(authentication);
        String plan = normalizePlan(body.get("plan"));
        if (plan.equalsIgnoreCase(user.getSubscriptionPlan() == null ? "" : user.getSubscriptionPlan())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have this subscription plan.");
        }
        int amount = pricingConfigService.amountForPlan(plan);
        String purchaseOrderId = "cvi-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);

        if (!khaltiPaymentService.isConfigured()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Khalti is not configured. Set app.khalti.secret-key (or KHALTI_SECRET_KEY) from test-admin.khalti.com."
            );
        }

        try {
            KhaltiPaymentService.InitiateResult result = khaltiPaymentService.initiate(
                    purchaseOrderId,
                    "CV Insight " + PLAN_NAMES.get(plan),
                    amount,
                    user.getUsername(),
                    user.getEmail(),
                    user.getContact()
            );

            paymentRecordRepository.save(PaymentRecord.builder()
                    .userEmail(user.getEmail())
                    .plan(plan)
                    .gateway("khalti")
                    .reference(result.pidx())
                    .status("PENDING")
                    .amount(amount)
                    .build());

            Map<String, String> response = new LinkedHashMap<>();
            response.put("paymentUrl", result.paymentUrl());
            response.put("pidx", result.pidx());
            response.put("mode", khaltiPaymentService.isSimulateMode() ? "simulate" : "sandbox");
            return ResponseEntity.ok(response);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Could not start Khalti payment: " + ex.getMessage()
            );
        }
    }

    @PostMapping("/esewa/init")
    public ResponseEntity<Map<String, Object>> esewaInit(
            Authentication authentication,
            @RequestBody Map<String, String> body
    ) {
        User user = currentUser(authentication);
        String plan = normalizePlan(body.get("plan"));
        if (plan.equalsIgnoreCase(user.getSubscriptionPlan() == null ? "" : user.getSubscriptionPlan())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have this subscription plan.");
        }
        String transactionUuid = "cvi-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        int amount = pricingConfigService.amountForPlan(plan);

        paymentRecordRepository.save(PaymentRecord.builder()
                .userEmail(user.getEmail())
                .plan(plan)
                .gateway("esewa")
                .reference(transactionUuid)
                .status("PENDING")
                .amount(amount)
                .build());

        if (!esewaPaymentService.isConfigured()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "eSewa sandbox is not configured."
            );
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("actionUrl", esewaPaymentService.getFormUrl());
        response.put("fields", esewaPaymentService.buildPaymentFields(transactionUuid, amount));
        response.put("mode", "sandbox");
        return ResponseEntity.ok(response);
    }

    @PostMapping("/khalti/verify")
    public ResponseEntity<Map<String, Object>> khaltiVerify(
            Authentication authentication,
            @RequestBody Map<String, String> body
    ) {
        String pidx = body.get("pidx");
        if (pidx == null || pidx.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "pidx is required");
        }

        if (khaltiPaymentService.isConfigured()) {
            try {
                KhaltiPaymentService.LookupResult lookup = khaltiPaymentService.lookup(pidx);
                if (!khaltiPaymentService.isCompleted(lookup)) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "Khalti payment is not completed (status: " + lookup.status() + ")"
                    );
                }
            } catch (ResponseStatusException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_GATEWAY,
                        "Could not verify Khalti payment: " + ex.getMessage()
                );
            }
        }

        return ResponseEntity.ok(completePayment(authentication.getName(), pidx));
    }

    @PostMapping("/esewa/verify")
    public ResponseEntity<Map<String, Object>> esewaVerify(
            Authentication authentication,
            @RequestBody Map<String, String> body
    ) {
        String data = body.get("data");
        if (data == null || data.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "data is required");
        }

        String reference;
        if (esewaPaymentService.isConfigured()) {
            try {
                EsewaPaymentService.CallbackData callback = esewaPaymentService.decodeCallback(data);
                EsewaPaymentService.StatusResult status = esewaPaymentService.checkTransactionStatus(
                        callback.transactionUuid(),
                        callback.totalAmount()
                );
                if (!esewaPaymentService.isPaymentSuccessful(callback, status)) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "eSewa payment is not completed (status: " + status.status() + ")"
                    );
                }
                reference = callback.transactionUuid();
            } catch (ResponseStatusException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_GATEWAY,
                        "Could not verify eSewa payment: " + ex.getMessage()
                );
            }
        } else {
            reference = extractEsewaReference(data);
        }

        return ResponseEntity.ok(completePayment(authentication.getName(), reference));
    }

    private Map<String, Object> completePayment(String email, String reference) {
        PaymentRecord record = paymentRecordRepository.findByReference(reference)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));

        if (!record.getUserEmail().equalsIgnoreCase(email)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Payment does not belong to this user");
        }

        boolean alreadyPaid = "COMPLETED".equalsIgnoreCase(record.getStatus()) && record.getPaidAt() != null;
        if (!alreadyPaid) {
            record.setStatus("COMPLETED");
            record.setPaidAt(LocalDateTime.now());
            if (record.getAmount() == null) {
                record.setAmount(pricingConfigService.amountForPlan(record.getPlan()));
            }
            paymentRecordRepository.save(record);
        }

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        user.setSubscriptionPlan(record.getPlan());
        userRepository.save(user);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "COMPLETED");
        result.put("plan", record.getPlan());
        result.put("planName", PLAN_NAMES.getOrDefault(record.getPlan(), record.getPlan()));
        result.put("gateway", record.getGateway());
        result.put("reference", record.getReference());
        result.put("amount", record.getAmount() == null ? 0 : record.getAmount());
        result.put("currency", "NPR");
        result.put("email", record.getUserEmail());
        result.put("paidAt", record.getPaidAt() == null
                ? LocalDateTime.now().toString()
                : record.getPaidAt().toString());
        result.put("invoiceNumber", invoiceNumber(record));
        return result;
    }

    private String invoiceNumber(PaymentRecord record) {
        String suffix = record.getId() == null
                ? record.getReference()
                : String.format("%06d", record.getId());
        return "CVI-" + suffix;
    }

    private String extractEsewaReference(String encodedData) {
        try {
            String json = new String(Base64.getDecoder().decode(encodedData), StandardCharsets.UTF_8);
            int idx = json.indexOf("transaction_uuid");
            if (idx >= 0) {
                int start = json.indexOf(':', idx) + 1;
                String slice = json.substring(start).replaceAll("[\"{}\\s]", "");
                int comma = slice.indexOf(',');
                return comma > 0 ? slice.substring(0, comma) : slice;
            }
        } catch (IllegalArgumentException ignored) {
            // fall through — treat raw value as reference
        }
        return encodedData;
    }

    private String normalizePlan(String plan) {
        if (plan == null || plan.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "plan is required");
        }
        String normalized = plan.trim().toLowerCase();
        if (!VALID_PLANS.contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid plan. Use pro, pro-year, enterprise, or enterprise-year.");
        }
        return normalized;
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }
}
