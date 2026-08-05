package com.cvinsight.respositories;

import com.cvinsight.entities.Job;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface JobRepository extends JpaRepository<Job, Long> {
    List<Job> findByStatusIgnoreCase(String status);
    List<Job> findByPostedByEmailIgnoreCase(String email);
}
