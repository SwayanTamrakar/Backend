package com.cvinsight.respositories;

import com.cvinsight.entities.Resume;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ResumeRepository extends JpaRepository<Resume, Long> {
    List<Resume> findAllByCandidateEmailIgnoreCaseOrderByPrimaryResumeDescUploadedAtDesc(String email);

    Optional<Resume> findByIdAndCandidateEmailIgnoreCase(Long id, String email);

    Optional<Resume> findFirstByCandidateEmailIgnoreCaseAndPrimaryResumeTrue(String email);

    Optional<Resume> findFirstByCandidateEmailIgnoreCaseOrderByUploadedAtDesc(String email);

    long countByCandidateEmailIgnoreCase(String email);
}
