package com.example.briefdrop.repository;

import com.example.briefdrop.entity.UploadedFile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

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
}
