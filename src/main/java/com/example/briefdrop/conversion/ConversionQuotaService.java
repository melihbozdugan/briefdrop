package com.example.briefdrop.conversion;

import com.example.briefdrop.entity.FileConversionJob;
import com.example.briefdrop.entity.Plan;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.FileConversionJobRepository;
import com.example.briefdrop.repository.UserRepository;
import com.example.briefdrop.service.LimitService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Locale;

/**
 * Monthly AI conversion quota and atomic job enqueue.
 *
 * <p>The owner row is locked with {@code PESSIMISTIC_WRITE} while the quota is
 * counted and the new PENDING job is inserted, so two concurrent requests can
 * never over-book the monthly limit. Only PENDING, RUNNING and DONE jobs count;
 * FAILED jobs do not consume quota.</p>
 */
@Service
public class ConversionQuotaService {

    public static final List<String> QUOTA_STATUSES = List.of("PENDING", "RUNNING", "DONE");
    private static final int MAX_INSTRUCTION_LENGTH = 2000;

    private final FileConversionJobRepository jobRepository;
    private final UserRepository userRepository;
    private final LimitService limitService;
    private final int freeLimit;
    private final int proLimit;
    private final int lifetimeLimit;

    public ConversionQuotaService(FileConversionJobRepository jobRepository,
                                  UserRepository userRepository,
                                  LimitService limitService,
                                  @Value("${briefdrop.ai.conversion.quota.free:10}") int freeLimit,
                                  @Value("${briefdrop.ai.conversion.quota.pro:100}") int proLimit,
                                  @Value("${briefdrop.ai.conversion.quota.lifetime:250}") int lifetimeLimit) {
        this.jobRepository = jobRepository;
        this.userRepository = userRepository;
        this.limitService = limitService;
        this.freeLimit = freeLimit;
        this.proLimit = proLimit;
        this.lifetimeLimit = lifetimeLimit;
    }

    /**
     * Locks the owner row, verifies the quota and persists a PENDING job in the
     * same transaction.
     *
     * @throws ConversionQuotaExceededException when the monthly quota is full
     */
    @Transactional
    public FileConversionJob enqueue(User user, Project project, UploadedFile file,
                                     String sourceFilename, String targetFormat,
                                     String customInstruction, boolean handwritingHint) {
        User locked = userRepository.findByIdForUpdate(user.getId()).orElse(user);
        int limit = monthlyLimit(locked);
        long used = countUsedThisMonth(locked.getId());
        if (used >= limit) {
            throw new ConversionQuotaExceededException(used, limit);
        }

        FileConversionJob job = new FileConversionJob();
        job.setUser(locked);
        job.setProject(project);
        job.setUploadedFile(file);
        job.setSourceFilename(sourceFilename);
        job.setTargetFormat(targetFormat);
        job.setStatus("PENDING");
        job.setAttempts(0);
        job.setMaxAttempts(3);
        job.setNextRunAt(LocalDateTime.now());
        job.setHandwritingHint(handwritingHint);
        job.setCustomInstruction(normalizeInstruction(customInstruction));
        return jobRepository.saveAndFlush(job);
    }

    public int getMonthlyLimit(User user) {
        return monthlyLimit(user);
    }

    public long getUsedThisMonth(Long userId) {
        return countUsedThisMonth(userId);
    }

    public long countUsedThisMonth(Long userId) {
        LocalDateTime monthStart = YearMonth.now().atDay(1).atStartOfDay();
        return jobRepository.countByUserIdAndStatusInAndCreatedAtGreaterThanEqual(
            userId, QUOTA_STATUSES, monthStart);
    }

    private int monthlyLimit(User user) {
        String planName = "FREE";
        if (user != null) {
            try {
                Plan plan = limitService.getUserPlan(user);
                if (plan != null && plan.getName() != null && !plan.getName().isBlank()) {
                    planName = plan.getName();
                }
            } catch (RuntimeException ignored) {
                // Missing plan seed in a clean test database: fall back to FREE.
            }
        }
        return switch (planName.trim().toUpperCase(Locale.ROOT)) {
            case "PRO" -> proLimit;
            case "LIFETIME" -> lifetimeLimit;
            default -> freeLimit;
        };
    }

    private String normalizeInstruction(String customInstruction) {
        if (customInstruction == null) {
            return null;
        }
        String trimmed = customInstruction.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > MAX_INSTRUCTION_LENGTH
            ? trimmed.substring(0, MAX_INSTRUCTION_LENGTH)
            : trimmed;
    }
}
