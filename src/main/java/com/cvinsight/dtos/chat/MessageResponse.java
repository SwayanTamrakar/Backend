package com.cvinsight.dtos.chat;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class MessageResponse {
    private Long id;
    private Long conversationId;
    private String senderEmail;
    private String senderName;
    private String senderRole;
    private String body;
    private String createdAt;
    private boolean mine;
}
