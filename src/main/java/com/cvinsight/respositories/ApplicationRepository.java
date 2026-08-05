package com.cvinsight.respositories;

import com.cvinsight.entities.Application;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ApplicationRepository extends JpaRepository<Application, Long> {
    List<Application> findByCandidateEmailIgnoreCase(String email);
    List<Application> findByJobId(Long jobId);
    List<Application> findAllByOrderByScoreDesc();
}
