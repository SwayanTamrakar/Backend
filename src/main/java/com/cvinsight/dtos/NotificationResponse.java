package com.cvinsight.dtos;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class NotificationResponse {
    private Long id;
    private String title;
    private String body;
    private String time;
    private boolean read;
}
