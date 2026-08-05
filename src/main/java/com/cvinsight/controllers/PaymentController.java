package com.cvinsight.controllers;

import com.cvinsight.entities.PaymentRecord;
import com.cvinsight.entities.User;
import com.cvinsight.exceptions.ResourceNotFoundException;
import com.cvinsight.respositories.PaymentRecordRepository;
import com.cvinsight.respositories.UserRepository;
import com.cvinsight.services.StripePaymentService;
import com.stripe.model.checkout.Session;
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
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/payments")
@CrossOrigin(origins = "http://localhost:5173")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentRecordRepository paymentRecordRepository;
    private final UserRepository userRepository;
    private final StripePaymentService stripePaymentService;

    private static final Map<String, Integer> PLAN_AMOUNTS = Map.of(
            "pro", 999,
            "enterprise", 2499
    );

    private static final Map<String, String> PLAN_NAMES = Map.of(
            "pro", "Pro",
            "enterprise", "Enterprise"
    );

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
        String pidx = "khalti_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        paymentRecordRepository.save(PaymentRecord.builder()
                .userEmail(user.getEmail())
                .plan(plan)
                .gateway("khalti")
                .reference(pidx)
                .status("PENDING")
                .amount(PLAN_AMOUNTS.get(plan))
                .build());

        String paymentUrl = demoUrl("khalti", pidx, plan, PLAN_AMOUNTS.get(plan));
        return ResponseEntity.ok(Map.of(
                "paymentUrl", paymentUrl,
                "pidx", pidx
        ));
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
        String transactionUuid = "esewa_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        int amount = PLAN_AMOUNTS.get(plan);

        paymentRecordRepository.save(PaymentRecord.builder()
                .userEmail(user.getEmail())
                .plan(plan)
                .gateway("esewa")
                .reference(transactionUuid)
                .status("PENDING")
                .amount(amount)
                .build());

        String actionUrl = demoUrl("esewa", transactionUuid, plan, amount);

        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("amount", String.valueOf(amount));
        fields.put("tax_amount", "0");
        fields.put("total_amount", String.valueOf(amount));
        fields.put("transaction_uuid", transactionUuid);
        fields.put("product_code", "EPAYTEST");
        fields.put("product_service_charge", "0");
        fields.put("product_delivery_charge", "0");
        fields.put("success_url", "http://localhost:5173/payment/success");
        fields.put("failure_url", "http://localhost:5173/payment/failure");
        fields.put("signed_field_names", "total_amount,transaction_uuid,product_code");
        fields.put("signature", "demo");

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("actionUrl", actionUrl);
        response.put("fields", fields);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/stripe/init")
    public ResponseEntity<Map<String, String>> stripeInit(
            Authentication authentication,
            @RequestBody Map<String, String> body
    ) {
        User user = currentUser(authentication);
        String plan = normalizePlan(body.get("plan"));
        if (plan.equalsIgnoreCase(user.getSubscriptionPlan() == null ? "" : user.getSubscriptionPlan())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have this subscription plan.");
        }
        String localRef = "stripe_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        int amount = PLAN_AMOUNTS.get(plan);

        if (!stripePaymentService.isConfigured()) {
            // Demo mode — same pattern as Khalti when Stripe keys are not set
            paymentRecordRepository.save(PaymentRecord.builder()
                    .userEmail(user.getEmail())
                    .plan(plan)
                    .gateway("stripe")
                    .reference(localRef)
                    .status("PENDING")
                    .amount(amount)
                    .build());
            return ResponseEntity.ok(Map.of(
                    "paymentUrl", demoUrl("stripe", localRef, plan, amount),
                    "sessionId", localRef,
                    "mode", "demo"
            ));
        }

        try {
            Session session = stripePaymentService.createCheckoutSession(
                    plan,
                    PLAN_NAMES.get(plan),
                    amount,
                    user.getEmail(),
                    localRef
            );

            paymentRecordRepository.save(PaymentRecord.builder()
                    .userEmail(user.getEmail())
                    .plan(plan)
                    .gateway("stripe")
                    .reference(session.getId())
                    .status("PENDING")
                    .amount(amount)
                    .build());

            return ResponseEntity.ok(Map.of(
                    "paymentUrl", session.getUrl(),
                    "sessionId", session.getId(),
                    "mode", "live"
            ));
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Could not start Stripe Checkout: " + ex.getMessage()
            );
        }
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
        String reference = extractEsewaReference(data);
        return ResponseEntity.ok(completePayment(authentication.getName(), reference));
    }

    @PostMapping("/stripe/verify")
    public ResponseEntity<Map<String, Object>> stripeVerify(
            Authentication authentication,
            @RequestBody Map<String, String> body
    ) {
        String sessionId = body.get("sessionId");
        if (sessionId == null || sessionId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "sessionId is required");
        }

        // Real Stripe Checkout sessions start with cs_
        if (stripePaymentService.isConfigured() && sessionId.startsWith("cs_")) {
            try {
                Session session = stripePaymentService.retrieveSession(sessionId);
                String paymentStatus = session.getPaymentStatus() == null
                        ? ""
                        : session.getPaymentStatus().toLowerCase(Locale.ROOT);
                if (!"paid".equals(paymentStatus)) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "Stripe payment is not completed yet (status: " + paymentStatus + ")"
                    );
                }

                Map<String, String> meta = stripePaymentService.metadata(session);
                String email = meta.getOrDefault("userEmail", authentication.getName());
                if (!email.equalsIgnoreCase(authentication.getName())) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Payment does not belong to this user");
                }

                return ResponseEntity.ok(completePayment(authentication.getName(), sessionId));
            } catch (ResponseStatusException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_GATEWAY,
                        "Could not verify Stripe payment: " + ex.getMessage()
                );
            }
        }

        return ResponseEntity.ok(completePayment(authentication.getName(), sessionId));
    }

    private Map<String, Object> completePayment(String email, String reference) {
        PaymentRecord record = paymentRecordRepository.findByReference(reference)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));

        if (!record.getUserEmail().equalsIgnoreCase(email)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Payment does not belong to this user");
        }

        // Keep the original paid timestamp if the success page is reloaded.
        boolean alreadyPaid = "COMPLETED".equalsIgnoreCase(record.getStatus()) && record.getPaidAt() != null;
        if (!alreadyPaid) {
            record.setStatus("COMPLETED");
            record.setPaidAt(LocalDateTime.now());
            if (record.getAmount() == null) {
                record.setAmount(PLAN_AMOUNTS.get(record.getPlan()));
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
        if (!PLAN_AMOUNTS.containsKey(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid plan. Use pro or enterprise.");
        }
        return normalized;
    }

    private String demoUrl(String gateway, String reference, String plan, int amount) {
        return "http://localhost:5173/payment/demo"
                + "?gateway=" + gateway
                + "&reference=" + reference
                + "&plan=" + plan
                + "&amount=" + amount;
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }
}
