package com.cvinsight.dtos;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ResendOtpResponse {
    private String message;
    /** Present when email delivery failed but OTP verification is still required */
    private String otp;
}
