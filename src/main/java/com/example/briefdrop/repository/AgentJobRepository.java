package com.example.briefdrop.repository;

import com.example.briefdrop.entity.AgentJob;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

@Repository
public interface AgentJobRepository extends JpaRepository<AgentJob, Long> {

    List<AgentJob> findTop10ByStatusAndNextRunAtLessThanEqualOrderByNextRunAtAsc(String status, LocalDateTime now);

    boolean existsByProjectIdAndJobTypeAndStatusIn(Long projectId, String jobType, Collection<String> statuses);
}
