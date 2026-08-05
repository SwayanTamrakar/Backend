package com.cvinsight.respositories;

import com.cvinsight.entities.AdminActivity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AdminActivityRepository extends JpaRepository<AdminActivity, Long> {
    List<AdminActivity> findTop50ByOrderByCreatedAtDesc();
}
