package com.cvinsight.dtos;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RegisterResponse {
    private String message;
    /** true = user must enter OTP; false = account already saved in users table */
    private boolean requiresOtp;
    /** Present when email could not be sent — use this OTP on the verify page */
    private String otp;
}
