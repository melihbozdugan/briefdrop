package com.example.briefdrop.service;

import com.example.briefdrop.entity.User;
import com.example.briefdrop.entity.Plan;
import com.example.briefdrop.entity.Subscription;
import com.example.briefdrop.repository.PlanRepository;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.SubscriptionRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import org.springframework.stereotype.Service;

@Service
public class LimitService {

    private final SubscriptionRepository subscriptionRepository;
    private final PlanRepository planRepository;
    private final ProjectRepository projectRepository;
    private final UploadedFileRepository uploadedFileRepository;

    public LimitService(SubscriptionRepository subscriptionRepository, PlanRepository planRepository,
                        ProjectRepository projectRepository, UploadedFileRepository uploadedFileRepository) {
        this.subscriptionRepository = subscriptionRepository;
        this.planRepository = planRepository;
        this.projectRepository = projectRepository;
        this.uploadedFileRepository = uploadedFileRepository;
    }

    public Plan getUserPlan(User user) {
        return subscriptionRepository.findByUserIdAndStatus(user.getId(), "ACTIVE")
            .map(Subscription::getPlan)
            .orElseGet(() -> planRepository.findByName("FREE").orElseThrow());
    }

    public boolean canCreateProject(User user) {
        Plan plan = getUserPlan(user);
        long count = projectRepository.countByUserId(user.getId());
        return count < plan.getMaxProjects();
    }

    public long getStorageUsedMb(User user) {
        // Simplified: sum of uploaded file sizes across all user projects
        return uploadedFileRepository.findAll().stream()
            .filter(f -> f.getFileSize() != null)
            .mapToLong(f -> f.getFileSize() != null ? f.getFileSize() : 0)
            .sum() / (1024 * 1024);
    }
}
