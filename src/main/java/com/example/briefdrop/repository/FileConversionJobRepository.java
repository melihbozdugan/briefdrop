package com.example.briefdrop.repository;

import com.example.briefdrop.entity.FileConversionJob;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

@Repository
public interface FileConversionJobRepository extends JpaRepository<FileConversionJob, Long> {

    List<FileConversionJob> findTop10ByStatusAndNextRunAtLessThanEqualOrderByNextRunAtAsc(
        String status, LocalDateTime now);

    List<FileConversionJob> findByStatus(String status);

    List<FileConversionJob> findByStatusAndUpdatedAtBefore(String status, LocalDateTime cutoff);

    List<FileConversionJob> findByProjectIdOrderByCreatedAtDesc(Long projectId);

    List<FileConversionJob> findByProjectIdAndUploadedFileIdOrderByCreatedAtDesc(
        Long projectId, Long uploadedFileId);

    /**
     * Counts jobs that consume the monthly quota. FAILED jobs are intentionally
     * excluded so a failed conversion gives the slot back.
     */
    long countByUserIdAndStatusInAndCreatedAtGreaterThanEqual(
        Long userId, Collection<String> statuses, LocalDateTime from);

    /**
     * Atomically claims one pending job. Returns 1 only for the poller that won
     * the race, so two nodes/threads can never execute the same job.
     */
    @org.springframework.transaction.annotation.Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE FileConversionJob j SET j.status = 'RUNNING', j.attempts = j.attempts + 1, "
        + "j.updatedAt = :now WHERE j.id = :id AND j.status = 'PENDING'")
    int claimPendingJob(@Param("id") Long id, @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM FileConversionJob j WHERE j.project.id = :projectId")
    int deleteByProjectId(@Param("projectId") Long projectId);
}
