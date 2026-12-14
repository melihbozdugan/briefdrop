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

    @Query("SELECT f FROM UploadedFile f JOIN FETCH f.formField WHERE f.project.id = :projectId")
    List<UploadedFile> findByProjectIdWithFormField(@Param("projectId") Long projectId);

    /**
     * Loads everything verification needs (project, owner, template fields and
     * the form field) in one query so the external AI/OCR call can run without
     * an open persistence context.
     */
    @Query("SELECT DISTINCT f FROM UploadedFile f "
        + "JOIN FETCH f.project p "
        + "JOIN FETCH p.user "
        + "LEFT JOIN FETCH p.template t "
        + "LEFT JOIN FETCH t.fields "
        + "JOIN FETCH f.formField "
        + "WHERE f.id = :id")
    Optional<UploadedFile> findByIdWithVerificationContext(@Param("id") Long id);

    void deleteByProjectId(Long projectId);

    Optional<UploadedFile> findByProjectIdAndFormFieldId(Long projectId, Long formFieldId);

    long countByProjectId(Long projectId);

    @Query("SELECT COUNT(u) FROM UploadedFile u WHERE u.project.id IN :projectIds")
    long countByProjectIds(@Param("projectIds") Collection<Long> projectIds);

    long countByProjectIdAndAiStatus(Long projectId, String aiStatus);

    @Query("SELECT COALESCE(SUM(f.fileSize), 0) FROM UploadedFile f WHERE f.project.user.id = :userId")
    long sumFileSizeByUserId(@Param("userId") Long userId);

    /**
     * Number of distinct checklist fields that are genuinely complete, grouped
     * by project. A field with any NEEDS_FIX or ERROR submission is excluded so
     * the dashboard percentage matches the portal's per-row state.
     */
    @Query("SELECT u.project.id, COUNT(DISTINCT u.formField.id) FROM UploadedFile u "
        + "WHERE u.project.id IN :projectIds "
        + "AND NOT EXISTS (SELECT 1 FROM UploadedFile x WHERE x.project.id = u.project.id "
        + "AND x.formField.id = u.formField.id AND x.aiStatus IN ('NEEDS_FIX', 'ERROR')) "
        + "GROUP BY u.project.id")
    List<Object[]> countProvisionedFieldsByProjectIds(@Param("projectIds") Collection<Long> projectIds);

    @Query("SELECT DISTINCT u.project.id FROM UploadedFile u "
        + "WHERE u.project.id IN :projectIds AND u.aiStatus = 'NEEDS_FIX'")
    List<Long> findProjectIdsWithNeedsFix(@Param("projectIds") Collection<Long> projectIds);
}
