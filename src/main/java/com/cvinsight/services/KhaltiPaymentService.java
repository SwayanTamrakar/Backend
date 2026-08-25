package com.cvinsight.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class KhaltiPaymentService {

    private final RestClient.Builder restClientBuilder;
    private final ObjectMapper objectMapper;

    @Value("${app.khalti.secret-key:}")
    private String secretKey;

    @Value("${app.khalti.base-url:https://dev.khalti.com/api/v2}")
    private String baseUrl;

    @Value("${app.khalti.simulate-payments:false}")
    private boolean simulatePayments;

    @Value("${app.khalti.return-url:http://localhost:5173/payment/success}")
    private String returnUrl;

    @Value("${app.khalti.website-url:http://localhost:5173}")
    private String websiteUrl;

    public boolean isConfigured() {
        return simulatePayments || hasRealSecretKey();
    }

    public boolean isSimulateMode() {
        return simulatePayments && !hasRealSecretKey();
    }

    public InitiateResult initiate(
            String purchaseOrderId,
            String purchaseOrderName,
            long amountNpr,
            String customerName,
            String customerEmail,
            String customerPhone
    ) {
        if (!isConfigured()) {
            throw new IllegalStateException("Khalti secret key is not configured.");
        }

        long amountPaisa = amountNpr * 100L;
        if (amountPaisa < 1000) {
            throw new IllegalArgumentException("Khalti amount must be at least NPR 10 (1000 paisa).");
        }

        if (isSimulateMode()) {
            String pidx = "sim-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            String paymentUrl = returnUrl
                    + (returnUrl.contains("?") ? "&" : "?")
                    + "pidx=" + pidx
                    + "&status=Completed"
                    + "&purchase_order_id=" + purchaseOrderId;
            return new InitiateResult(pidx, paymentUrl);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("return_url", returnUrl);
        payload.put("website_url", websiteUrl);
        payload.put("amount", amountPaisa);
        payload.put("purchase_order_id", purchaseOrderId);
        payload.put("purchase_order_name", purchaseOrderName);

        Map<String, String> customerInfo = new LinkedHashMap<>();
        customerInfo.put("name", customerName == null || customerName.isBlank() ? "CV Insight User" : customerName);
        customerInfo.put("email", customerEmail);
        if (customerPhone != null && !customerPhone.isBlank()) {
            customerInfo.put("phone", customerPhone);
        }
        payload.put("customer_info", customerInfo);

        RestClient client = restClientBuilder.build();
        String responseBody = client.post()
                .uri(initiateUrl())
                .contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Key " + secretKey.trim())
                .body(payload)
                .retrieve()
                .onStatus(HttpStatusCode::isError, (request, response) -> {
                    throw new ResponseStatusException(
                            org.springframework.http.HttpStatus.BAD_GATEWAY,
                            "Khalti initiate failed: " + readBody(response)
                    );
                })
                .body(String.class);

        try {
            JsonNode json = objectMapper.readTree(responseBody);
            String pidx = textOrNull(json, "pidx");
            String paymentUrl = textOrNull(json, "payment_url");
            if (pidx == null || paymentUrl == null) {
                throw new ResponseStatusException(
                        org.springframework.http.HttpStatus.BAD_GATEWAY,
                        "Unexpected Khalti initiate response: " + responseBody
                );
            }
            return new InitiateResult(pidx, paymentUrl);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_GATEWAY,
                    "Could not parse Khalti initiate response: " + ex.getMessage()
            );
        }
    }

    public LookupResult lookup(String pidx) {
        if (!isConfigured()) {
            throw new IllegalStateException("Khalti secret key is not configured.");
        }
        if (pidx == null || pidx.isBlank()) {
            throw new IllegalArgumentException("pidx is required");
        }

        if (isSimulateMode() || (pidx != null && pidx.startsWith("sim-"))) {
            return new LookupResult(pidx, "Completed", "sim-txn-" + pidx, null);
        }

        RestClient client = restClientBuilder.build();
        String responseBody = client.post()
                .uri(lookupUrl())
                .contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Key " + secretKey.trim())
                .body(Map.of("pidx", pidx))
                .retrieve()
                .onStatus(HttpStatusCode::isError, (request, response) -> {
                    throw new ResponseStatusException(
                            org.springframework.http.HttpStatus.BAD_GATEWAY,
                            "Khalti lookup failed: " + readBody(response)
                    );
                })
                .body(String.class);

        try {
            JsonNode json = objectMapper.readTree(responseBody);
            String status = textOrNull(json, "status");
            String transactionId = textOrNull(json, "transaction_id");
            JsonNode totalAmountNode = json.get("total_amount");
            Long totalAmountPaisa = totalAmountNode == null || totalAmountNode.isNull()
                    ? null
                    : totalAmountNode.asLong();
            return new LookupResult(
                    textOrNull(json, "pidx"),
                    status,
                    transactionId,
                    totalAmountPaisa
            );
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_GATEWAY,
                    "Could not parse Khalti lookup response: " + ex.getMessage()
            );
        }
    }

    public boolean isCompleted(LookupResult result) {
        return result != null && "Completed".equalsIgnoreCase(result.status());
    }

    private boolean hasRealSecretKey() {
        return secretKey != null
                && !secretKey.isBlank()
                && !secretKey.startsWith("${")
                && !secretKey.contains("YOUR_KHALTI")
                && !secretKey.contains("placeholder");
    }

    private String initiateUrl() {
        return trimSlash(baseUrl) + "/epayment/initiate/";
    }

    private String lookupUrl() {
        return trimSlash(baseUrl) + "/epayment/lookup/";
    }

    private String trimSlash(String url) {
        if (url == null || url.isBlank()) {
            return "https://dev.khalti.com/api/v2";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private String textOrNull(JsonNode json, String field) {
        JsonNode node = json.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        return node.asText();
    }

    private String readBody(org.springframework.http.client.ClientHttpResponse response) {
        try {
            return new String(response.getBody().readAllBytes());
        } catch (Exception ex) {
            try {
                return response.getStatusCode().toString();
            } catch (Exception ignored) {
                return "HTTP error";
            }
        }
    }

    public record InitiateResult(String pidx, String paymentUrl) {}

    public record LookupResult(String pidx, String status, String transactionId, Long totalAmountPaisa) {}
}
