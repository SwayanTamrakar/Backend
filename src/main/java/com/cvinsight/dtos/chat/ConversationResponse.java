package com.cvinsight.dtos.chat;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class ConversationResponse {
    private Long id;
    private String recruiterEmail;
    private String recruiterName;
    private String candidateEmail;
    private String candidateName;
    private String otherEmail;
    private String otherName;
    private String lastMessage;
    private String updatedAt;
    /** Unread messages for the current user in this conversation. */
    private int unreadCount;
}
