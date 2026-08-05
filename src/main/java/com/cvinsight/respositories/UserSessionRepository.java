package com.cvinsight.respositories;

import com.cvinsight.entities.UserSession;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface UserSessionRepository extends JpaRepository<UserSession, Long> {
    Optional<UserSession> findByTokenJti(String tokenJti);

    List<UserSession> findByEmailIgnoreCaseOrderByLastSeenAtDesc(String email);

    List<UserSession> findByActiveTrueOrderByLastSeenAtDesc();

    List<UserSession> findAllByOrderByLastSeenAtDesc();
}
