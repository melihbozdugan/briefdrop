package com.example.briefdrop.repository;

import com.example.briefdrop.entity.Project;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ProjectRepository extends JpaRepository<Project, Long> {

    List<Project> findByUserIdOrderByCreatedAtDesc(Long userId);

    Optional<Project> findByIdAndUserId(Long id, Long userId);

    boolean existsByTemplateId(Long templateId);

    Optional<Project> findByMagicToken(String magicToken);

    Optional<Project> findBySlug(String slug);

    boolean existsBySlug(String slug);

    @Query("SELECT p FROM Project p WHERE p.slug IS NULL OR p.slug = ''")
    List<Project> findWithoutSlug();

    /** Full context for packaging a brief outside a database transaction. */
    @Query("SELECT DISTINCT p FROM Project p "
        + "JOIN FETCH p.user "
        + "LEFT JOIN FETCH p.template t "
        + "LEFT JOIN FETCH t.fields "
        + "WHERE p.id = :id")
    Optional<Project> findByIdWithPackagingContext(@Param("id") Long id);

    List<Project> findByUserIdAndAutoReminderEnabledTrueOrderByDueDateAsc(Long userId);

    /** Candidates for the scheduled reminder sweep, soonest deadline first. */
    List<Project> findByAutoReminderEnabledTrueOrderByDueDateAsc();

    /**
     * Reminder candidates with the template and its fields eagerly loaded, so
     * the sweep can build the e-mail outside the persistence context without a
     * {@code LazyInitializationException}.
     */
    @Query("SELECT DISTINCT p FROM Project p "
        + "LEFT JOIN FETCH p.template t "
        + "LEFT JOIN FETCH t.fields "
        + "WHERE p.autoReminderEnabled = true "
        + "ORDER BY p.dueDate ASC")
    List<Project> findReminderCandidatesWithTemplateAndFields();

    long countByUserId(Long userId);

    long countByUserIdAndStatus(Long userId, String status);

    long countByUserIdAndStatusNot(Long userId, String status);

    List<Project> findByAutoChaseEmailTrueAndStatusNot(String status);
}
