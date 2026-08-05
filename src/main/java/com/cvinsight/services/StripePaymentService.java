package com.cvinsight.services;

import com.stripe.Stripe;
import com.stripe.exception.StripeException;
import com.stripe.model.checkout.Session;
import com.stripe.param.checkout.SessionCreateParams;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class StripePaymentService {

    @Value("${stripe.secret.key:}")
    private String secretKey;

    @Value("${stripe.success.url:http://localhost:5173/payment/success?session_id={CHECKOUT_SESSION_ID}}")
    private String successUrl;

    @Value("${stripe.cancel.url:http://localhost:5173/payment/failure}")
    private String cancelUrl;

    @PostConstruct
    void init() {
        if (isConfigured()) {
            Stripe.apiKey = secretKey.trim();
        }
    }

    public boolean isConfigured() {
        return secretKey != null
                && !secretKey.isBlank()
                && !secretKey.startsWith("${")
                && !secretKey.contains("YOUR_STRIPE")
                && !secretKey.contains("placeholder");
    }

    public Session createCheckoutSession(
            String plan,
            String planName,
            long amountNpr,
            String userEmail,
            String clientReference
    ) throws StripeException {
        if (!isConfigured()) {
            throw new IllegalStateException("Stripe secret key is not configured.");
        }

        SessionCreateParams params = SessionCreateParams.builder()
                .setMode(SessionCreateParams.Mode.PAYMENT)
                .setSuccessUrl(successUrl)
                .setCancelUrl(cancelUrl)
                .setClientReferenceId(clientReference)
                .putMetadata("plan", plan)
                .putMetadata("userEmail", userEmail)
                .putMetadata("reference", clientReference)
                .addLineItem(
                        SessionCreateParams.LineItem.builder()
                                .setQuantity(1L)
                                .setPriceData(
                                        SessionCreateParams.LineItem.PriceData.builder()
                                                .setCurrency("npr")
                                                .setUnitAmount(amountNpr * 100) // paisa
                                                .setProductData(
                                                        SessionCreateParams.LineItem.PriceData.ProductData.builder()
                                                                .setName("CV Insight " + planName + " Plan")
                                                                .setDescription("Monthly subscription")
                                                                .build()
                                                )
                                                .build()
                                )
                                .build()
                )
                .build();

        return Session.create(params);
    }

    public Session retrieveSession(String sessionId) throws StripeException {
        if (!isConfigured()) {
            throw new IllegalStateException("Stripe secret key is not configured.");
        }
        return Session.retrieve(sessionId);
    }

    public Map<String, String> metadata(Session session) {
        return session.getMetadata() == null ? Map.of() : session.getMetadata();
    }
}
