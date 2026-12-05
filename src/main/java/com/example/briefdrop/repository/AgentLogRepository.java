package com.example.briefdrop.repository;

import com.example.briefdrop.entity.AgentLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface AgentLogRepository extends JpaRepository<AgentLog, Long> {

    List<AgentLog> findByProjectIdOrderByCreatedAtDesc(Long projectId);

    long countByProjectIdAndAgentNameAndAction(Long projectId, String agentName, String action);

    boolean existsByProjectIdAndAgentNameAndActionAndCreatedAtAfter(Long projectId, String agentName,
                                                                    String action, LocalDateTime after);
}
