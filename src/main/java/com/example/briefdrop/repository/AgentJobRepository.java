package com.example.briefdrop.repository;

import com.example.briefdrop.entity.AgentJob;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

@Repository
public interface AgentJobRepository extends JpaRepository<AgentJob, Long> {

    List<AgentJob> findTop10ByStatusAndNextRunAtLessThanEqualOrderByNextRunAtAsc(String status, LocalDateTime now);

    boolean existsByProjectIdAndJobTypeAndStatusIn(Long projectId, String jobType, Collection<String> statuses);

    List<AgentJob> findByStatus(String status);

    /**
     * Atomically claims one pending job. Returns 1 only for the poller that won
     * the race, so two nodes/threads can never execute the same job.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE AgentJob j SET j.status = 'RUNNING', j.attempts = j.attempts + 1, "
        + "j.updatedAt = :now WHERE j.id = :id AND j.status = 'PENDING'")
    int claimPendingJob(@Param("id") Long id, @Param("now") LocalDateTime now);
}
