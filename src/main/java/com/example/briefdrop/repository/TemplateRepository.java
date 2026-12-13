package com.example.briefdrop.repository;

import com.example.briefdrop.entity.Template;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TemplateRepository extends JpaRepository<Template, Long> {

    List<Template> findByUserIsNull();

    List<Template> findByUserId(Long userId);

    List<Template> findByUserIdOrUserIsNull(Long userId);

    List<Template> findByUserIsNullAndAdhocFalse();

    @Query("SELECT t FROM Template t WHERE (t.user.id = :userId OR t.user IS NULL) AND t.adhoc = false")
    List<Template> findAccessibleNonAdhoc(@Param("userId") Long userId);

    Optional<Template> findByIdAndUserId(Long id, Long userId);

    @Query("SELECT t FROM Template t WHERE t.id = :id AND (t.user.id = :userId OR t.user IS NULL)")
    Optional<Template> findAccessibleById(@Param("id") Long id, @Param("userId") Long userId);

    /**
     * Loads one template with its fields and owner eagerly so tests (and any
     * caller outside an open session) can inspect them safely.
     */
    @Query("SELECT DISTINCT t FROM Template t LEFT JOIN FETCH t.fields LEFT JOIN FETCH t.user WHERE t.id = :id")
    Optional<Template> findByIdWithFieldsAndUser(@Param("id") Long id);
}
