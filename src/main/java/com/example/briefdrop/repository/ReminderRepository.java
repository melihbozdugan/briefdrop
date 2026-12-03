package com.example.briefdrop.repository;

import com.example.briefdrop.entity.Reminder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface ReminderRepository extends JpaRepository<Reminder, Long> {

    List<Reminder> findByActiveTrueAndNextSendAtBefore(Instant now);

    void deleteByProjectId(Long projectId);
}
