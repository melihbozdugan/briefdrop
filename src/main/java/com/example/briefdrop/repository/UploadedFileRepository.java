package com.example.briefdrop.repository;

import com.example.briefdrop.entity.UploadedFile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UploadedFileRepository extends JpaRepository<UploadedFile, Long> {

    List<UploadedFile> findByProjectId(Long projectId);

    Optional<UploadedFile> findByProjectIdAndFormFieldId(Long projectId, Long formFieldId);

    long countByProjectId(Long projectId);
}
