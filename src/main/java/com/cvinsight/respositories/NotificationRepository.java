package com.cvinsight.respositories;

import com.cvinsight.entities.Notification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    List<Notification> findByRecipientEmailIgnoreCaseOrderByCreatedAtDesc(String email);
}
