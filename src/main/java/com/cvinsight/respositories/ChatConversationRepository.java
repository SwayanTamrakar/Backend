package com.cvinsight.respositories;

import com.cvinsight.entities.ChatConversation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ChatConversationRepository extends JpaRepository<ChatConversation, Long> {
    List<ChatConversation> findByRecruiterEmailIgnoreCaseOrderByUpdatedAtDesc(String email);

    List<ChatConversation> findByCandidateEmailIgnoreCaseOrderByUpdatedAtDesc(String email);

    Optional<ChatConversation> findByRecruiterEmailIgnoreCaseAndCandidateEmailIgnoreCase(
            String recruiterEmail,
            String candidateEmail
    );
}
