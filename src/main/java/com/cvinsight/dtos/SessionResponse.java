package com.cvinsight.dtos;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class SessionResponse {
    private Long id;
    private String email;
    private String username;
    private String role;
    private String ipAddress;
    private String userAgent;
    private boolean active;
    private boolean current;
    private String createdAt;
    private String lastSeenAt;
    private String expiresAt;
}
