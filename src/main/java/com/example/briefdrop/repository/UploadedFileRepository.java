package com.example.briefdrop.repository;

import com.example.briefdrop.entity.UploadedFile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface UploadedFileRepository extends JpaRepository<UploadedFile, Long> {

    List<UploadedFile> findByProjectId(Long projectId);

    void deleteByProjectId(Long projectId);

    Optional<UploadedFile> findByProjectIdAndFormFieldId(Long projectId, Long formFieldId);

    long countByProjectId(Long projectId);

    long countByProjectIdAndAiStatus(Long projectId, String aiStatus);

    @Query("SELECT COALESCE(SUM(f.fileSize), 0) FROM UploadedFile f WHERE f.project.user.id = :userId")
    long sumFileSizeByUserId(@Param("userId") Long userId);

    /**
     * Number of distinct checklist fields that already have an upload or a text
     * answer, grouped by project. Used to render list progress without N+1 queries.
     */
    @Query("SELECT u.project.id, COUNT(DISTINCT u.formField.id) FROM UploadedFile u "
        + "WHERE u.project.id IN :projectIds GROUP BY u.project.id")
    List<Object[]> countProvisionedFieldsByProjectIds(@Param("projectIds") Collection<Long> projectIds);

    @Query("SELECT DISTINCT u.project.id FROM UploadedFile u "
        + "WHERE u.project.id IN :projectIds AND u.aiStatus = 'NEEDS_FIX'")
    List<Long> findProjectIdsWithNeedsFix(@Param("projectIds") Collection<Long> projectIds);
}
