package com.cvinsight.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class EsewaPaymentService {

    private final RestClient.Builder restClientBuilder;
    private final ObjectMapper objectMapper;

    @Value("${esewa.secret.key:8gBm/:&EnhH.1/q}")
    private String secretKey;

    @Value("${esewa.product.code:EPAYTEST}")
    private String productCode;

    @Value("${esewa.form.url:https://rc-epay.esewa.com.np/api/epay/main/v2/form}")
    private String formUrl;

    @Value("${esewa.status.url:https://rc-epay.esewa.com.np/api/epay/transaction/status/}")
    private String statusUrl;

    @Value("${esewa.success.url:http://localhost:5173/payment/success}")
    private String successUrl;

    @Value("${esewa.failure.url:http://localhost:5173/payment/failure}")
    private String failureUrl;

    public boolean isConfigured() {
        return secretKey != null
                && !secretKey.isBlank()
                && !secretKey.startsWith("${")
                && productCode != null
                && !productCode.isBlank();
    }

    public Map<String, String> buildPaymentFields(String transactionUuid, int amountNpr) {
        if (!isConfigured()) {
            throw new IllegalStateException("eSewa is not configured.");
        }

        String amount = String.valueOf(amountNpr);
        String taxAmount = "0";
        String serviceCharge = "0";
        String deliveryCharge = "0";
        String totalAmount = amount;

        String signedFieldNames = "total_amount,transaction_uuid,product_code";
        String signature = signRequest(totalAmount, transactionUuid, productCode);

        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("amount", amount);
        fields.put("tax_amount", taxAmount);
        fields.put("total_amount", totalAmount);
        fields.put("transaction_uuid", transactionUuid);
        fields.put("product_code", productCode);
        fields.put("product_service_charge", serviceCharge);
        fields.put("product_delivery_charge", deliveryCharge);
        fields.put("success_url", successUrl);
        fields.put("failure_url", failureUrl);
        fields.put("signed_field_names", signedFieldNames);
        fields.put("signature", signature);
        return fields;
    }

    public CallbackData decodeCallback(String encodedData) {
        if (encodedData == null || encodedData.isBlank()) {
            throw new ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST,
                    "eSewa callback data is required"
            );
        }

        try {
            byte[] decoded = Base64.getDecoder().decode(encodedData);
            JsonNode json = objectMapper.readTree(decoded);

            String transactionCode = text(json, "transaction_code");
            String status = text(json, "status");
            String totalAmount = text(json, "total_amount");
            String transactionUuid = text(json, "transaction_uuid");
            String callbackProductCode = text(json, "product_code");
            String signedFieldNames = text(json, "signed_field_names");
            String signature = text(json, "signature");

            String message = buildSignedMessage(json, signedFieldNames);
            String expected = hmacSha256Base64(message, secretKey);
            if (!MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.UTF_8),
                    signature.getBytes(StandardCharsets.UTF_8)
            )) {
                throw new ResponseStatusException(
                        org.springframework.http.HttpStatus.BAD_REQUEST,
                        "Invalid eSewa callback signature"
                );
            }

            return new CallbackData(
                    transactionCode,
                    status,
                    totalAmount,
                    transactionUuid,
                    callbackProductCode,
                    signedFieldNames,
                    signature
            );
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST,
                    "Invalid eSewa callback data"
            );
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_GATEWAY,
                    "Could not decode eSewa callback: " + ex.getMessage()
            );
        }
    }

    public StatusResult checkTransactionStatus(String transactionUuid, String totalAmount) {
        if (!isConfigured()) {
            throw new IllegalStateException("eSewa is not configured.");
        }

        RestClient client = restClientBuilder.build();
        String responseBody = client.get()
                .uri(statusUrl + "?product_code={productCode}&total_amount={totalAmount}&transaction_uuid={transactionUuid}",
                        productCode,
                        totalAmount,
                        transactionUuid)
                .retrieve()
                .onStatus(HttpStatusCode::isError, (request, response) -> {
                    throw new ResponseStatusException(
                            org.springframework.http.HttpStatus.BAD_GATEWAY,
                            "eSewa status check failed"
                    );
                })
                .body(String.class);

        try {
            JsonNode json = objectMapper.readTree(responseBody);
            return new StatusResult(
                    text(json, "status"),
                    text(json, "transaction_uuid"),
                    text(json, "total_amount"),
                    text(json, "ref_id")
            );
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_GATEWAY,
                    "Could not parse eSewa status response: " + ex.getMessage()
            );
        }
    }

    public boolean isPaymentSuccessful(CallbackData callback, StatusResult status) {
        if (callback == null || status == null) {
            return false;
        }
        if (!"COMPLETE".equalsIgnoreCase(callback.status())) {
            return false;
        }
        if (!"COMPLETE".equalsIgnoreCase(status.status())) {
            return false;
        }
        if (!callback.transactionUuid().equalsIgnoreCase(status.transactionUuid())) {
            return false;
        }
        return callback.totalAmount().equals(status.totalAmount());
    }

    public String getFormUrl() {
        return formUrl;
    }

    private String signRequest(String totalAmount, String transactionUuid, String product) {
        String message = "total_amount=" + totalAmount
                + ",transaction_uuid=" + transactionUuid
                + ",product_code=" + product;
        return hmacSha256Base64(message, secretKey);
    }

    private String buildSignedMessage(JsonNode json, String signedFieldNames) {
        String[] fields = signedFieldNames.split(",");
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) {
                builder.append(',');
            }
            String field = fields[i].trim();
            builder.append(field).append('=').append(text(json, field));
        }
        return builder.toString();
    }

    private String text(JsonNode json, String field) {
        JsonNode node = json.get(field);
        if (node == null || node.isNull()) {
            return "";
        }
        return node.asText();
    }

    private String hmacSha256Base64(String message, String key) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hash = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(hash);
        } catch (Exception ex) {
            throw new IllegalStateException("Could not compute eSewa signature", ex);
        }
    }

    public record CallbackData(
            String transactionCode,
            String status,
            String totalAmount,
            String transactionUuid,
            String productCode,
            String signedFieldNames,
            String signature
    ) {}

    public record StatusResult(
            String status,
            String transactionUuid,
            String totalAmount,
            String refId
    ) {}
}
